package dk.nextstep.runningcoach.platform

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.core.RabbitAdmin
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.rabbitmq.RabbitMQContainer
import org.testcontainers.utility.DockerImageName
import tools.jackson.databind.json.JsonMapper

/**
 * The event river (platform/River.kt) against RabbitMQ in Testcontainers: the app sends the Events of the categories it
 * owns through the outbox, and stores the Events of the categories it receives as copies, once.
 */
@Import(RiverTest.RabbitConfiguration::class)
class RiverTest : IntegrationTest() {

    @TestConfiguration(proxyBeanMethods = false)
    class RabbitConfiguration {
        @Bean
        @ServiceConnection
        fun rabbitContainer(): RabbitMQContainer = RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"))
    }

    @Autowired private lateinit var eventStore: EventStore
    @Autowired private lateinit var rabbitTemplate: RabbitTemplate
    @Autowired private lateinit var jsonMapper: JsonMapper

    @Test
    fun `The app sends its own Events to the river in order, without password hashes`() {
        val queue = testQueue("river-out.#")
        val stream = "river-out:${UUID.randomUUID()}"
        eventStore.append(stream, 0L, listOf(NewEvent("SomethingHappened", mapOf("n" to 1)), NewEvent("SomethingHappened", mapOf("n" to 2, "passwordHash" to "\$2a\$secret"))))

        val first = receive(queue)
        val second = receive(queue)
        assertEquals("river-out.SomethingHappened", first.messageProperties.receivedRoutingKey)
        assertEquals("river-test", first.messageProperties.headers["source"])
        val body = jsonMapper.readTree(second.body)
        assertEquals(stream, body.path("streamId").asString())
        assertEquals(2L, body.path("version").asLong())
        assertEquals("", body.path("data").path("passwordHash").asString())
        assertEquals(1, jsonMapper.readTree(first.body).path("data").path("n").asInt())
    }

    @Test
    fun `Events from the other apps are stored as copies once, also when RabbitMQ delivers them again`() {
        val stream = "river-in:${UUID.randomUUID()}"
        val body = jsonMapper.writeValueAsBytes(
            mapOf("streamId" to stream, "version" to 1, "type" to "SomethingHappened", "data" to mapOf("n" to 7), "recordedAt" to "2026-11-14T10:00:00Z"),
        )
        repeat(2) { rabbitTemplate.send("nextstep.events", "river-in.SomethingHappened", Message(body, MessageProperties())) }

        val copy = waitFor { eventStore.readStream(stream).takeIf { it.isNotEmpty() } }
        Thread.sleep(1000)
        assertEquals(1, eventStore.readStream(stream).size)
        assertEquals(1L, copy.single().version)
        assertEquals(7, jsonMapper.readTree(copy.single().data).path("n").asInt())
    }

    private fun testQueue(routingKey: String): String {
        val admin = RabbitAdmin(rabbitTemplate.connectionFactory)
        // A plain durable queue: the template receives on another connection than the one that declared it.
        val queue = Queue("river-test-${UUID.randomUUID()}", true, false, false)
        admin.declareQueue(queue)
        admin.declareBinding(BindingBuilder.bind(queue).to(TopicExchange("nextstep.events", true, false)).with(routingKey))
        return queue.name
    }

    private fun receive(queue: String): Message = assertNotNull(rabbitTemplate.receive(queue, 10_000), "No message from the river")

    private fun <T : Any> waitFor(read: () -> T?): T {
        repeat(100) {
            read()?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("Timed out")
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun riverProperties(registry: DynamicPropertyRegistry) {
            registry.add("runningcoach.river.enabled") { "true" }
            registry.add("runningcoach.river.app") { "river-test" }
            registry.add("runningcoach.river.publish") { "river-out" }
            registry.add("runningcoach.river.consume") { "river-in" }
        }
    }
}
