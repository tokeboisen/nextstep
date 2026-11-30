package dk.nextstep.runningcoach.platform

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.eventstore.ReplicatedEvent
import dk.nextstep.runningcoach.eventstore.category
import java.nio.charset.StandardCharsets
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.AcknowledgeMode
import org.springframework.amqp.core.Binding
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.MessageListener
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.core.QueueBuilder
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/**
 * The event river between the NextStep apps (Administration, Athlete and Coach): RabbitMQ with one topic exchange.
 *
 * Each app sends the Events of the stream categories it owns ([publish]) – an outbox that reads its own event store in
 * order, so nothing is lost when RabbitMQ or the app restarts – and receives the categories it reacts to ([consume])
 * in its own durable queue, where Events wait while the app is stopped or being updated. Received Events are stored as
 * copies in the app's own event store, and the app reacts to them like to its own ([dk.nextstep.runningcoach.eventstore.EventsAppended]).
 *
 * The routing key is "<category>.<type>", e.g. "goal.PrimaryGoalSet". Without the river (`enabled: false`, the tests and
 * the single-database mode) all apps share one event store.
 */
@ConfigurationProperties("runningcoach.river")
data class RiverProperties(
    val enabled: Boolean = false,
    /** The app's name; its queue is "<app>.events". */
    val app: String = "running-coach",
    val exchange: String = "nextstep.events",
    /** The stream categories this app owns and sends. */
    val publish: List<String> = emptyList(),
    /** The stream categories this app receives from the others. */
    val consume: List<String> = emptyList(),
) {
    val queue: String get() = "$app.events"
}

@Configuration
@EnableConfigurationProperties(RiverProperties::class)
class RiverPropertiesConfiguration

@Configuration
@EnableScheduling
@ConditionalOnProperty("runningcoach.river.enabled", havingValue = "true")
class RiverConfiguration(private val river: RiverProperties) {

    /** The exchange, the app's durable queue and a binding per category it receives. */
    @Bean
    fun riverDeclarables(): Declarables {
        val exchange = TopicExchange(river.exchange, true, false)
        val queue = QueueBuilder.durable(river.queue).build()
        val bindings: List<Binding> = river.consume.filter { it.isNotBlank() }.map { BindingBuilder.bind(queue).to(exchange).with("$it.#") }
        return Declarables(listOf(exchange, queue) + bindings)
    }

    /** One consumer with one message at a time, so the Events of a stream are stored in order. */
    @Bean
    fun riverListener(connectionFactory: ConnectionFactory, consumer: RiverConsumer): SimpleMessageListenerContainer =
        SimpleMessageListenerContainer(connectionFactory).apply {
            setQueueNames(river.queue)
            setConcurrentConsumers(1)
            setPrefetchCount(1)
            acknowledgeMode = AcknowledgeMode.AUTO
            setDefaultRequeueRejected(true)
            setMessageListener(consumer)
        }
}

/** The outbox: sends the app's own Events in order and remembers how far it has come (table river_outbox). */
@Component
@ConditionalOnProperty("runningcoach.river.enabled", havingValue = "true")
class RiverPublisher(
    private val river: RiverProperties,
    private val eventStore: EventStore,
    private val rabbitTemplate: RabbitTemplate,
    private val jdbcClient: JdbcClient,
    private val jsonMapper: JsonMapper,
) {

    @Scheduled(fixedDelay = 500)
    fun publishNewEvents() {
        val from = jdbcClient.sql("SELECT position FROM river_outbox WHERE id = 1").query(Long::class.javaObjectType).single()
        val events = eventStore.eventsAfter(from, river.publish, BATCH)
        if (events.isEmpty()) return
        rabbitTemplate.invoke { operations ->
            for (event in events) {
                operations.send(river.exchange, "${category(event.streamId)}.${event.type}", message(event))
            }
            operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS)
        }
        jdbcClient.sql("UPDATE river_outbox SET position = :position WHERE id = 1").param("position", events.last().position).update()
        log.debug("Sent {} events to the river", events.size)
    }

    private fun message(event: RecordedEvent): Message {
        val body = jsonMapper.createObjectNode().apply {
            put("streamId", event.streamId)
            put("version", event.version)
            put("type", event.type)
            set("data", withoutSecrets(event))
            put("recordedAt", event.recordedAt.toString())
        }
        val properties = MessageProperties().apply {
            contentType = MessageProperties.CONTENT_TYPE_JSON
            contentEncoding = StandardCharsets.UTF_8.name()
            setHeader("source", river.app)
            messageId = "${event.streamId}#${event.version}"
        }
        return Message(jsonMapper.writeValueAsBytes(body), properties)
    }

    /** A user's password hash never leaves Administration (Create user, EVT-02; Reset password). */
    private fun withoutSecrets(event: RecordedEvent) = jsonMapper.readTree(event.data).also { data ->
        if (data is ObjectNode && data.has("passwordHash")) data.put("passwordHash", "")
    }

    private companion object {
        const val BATCH = 200
        const val CONFIRM_TIMEOUT_MS = 10_000L
        val log = LoggerFactory.getLogger(RiverPublisher::class.java)
    }
}

/** Stores the Events from the other apps as copies; a copy the store already has is skipped. */
@Component
@ConditionalOnProperty("runningcoach.river.enabled", havingValue = "true")
class RiverConsumer(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) : MessageListener {

    override fun onMessage(message: Message) {
        val body = try {
            jsonMapper.readTree(message.body)
        } catch (e: RuntimeException) {
            // A message that can never be read is logged and dropped, so it does not block the queue.
            log.error("Dropped an unreadable message from the river: {}", e.message)
            return
        }
        val event = ReplicatedEvent(
            streamId = body.path("streamId").asString(),
            version = body.path("version").asLong(),
            type = body.path("type").asString(),
            data = jsonMapper.writeValueAsString(body.path("data")),
            recordedAt = Instant.parse(body.path("recordedAt").asString()),
        )
        // A database error throws, and RabbitMQ delivers the message again.
        if (eventStore.appendReplica(event)) log.debug("Stored {} #{} from the river", event.streamId, event.version)
    }

    private companion object {
        val log = LoggerFactory.getLogger(RiverConsumer::class.java)
    }
}
