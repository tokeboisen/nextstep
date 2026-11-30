package dk.nextstep.runningcoach.eventstore

import java.sql.ResultSet
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.json.JsonMapper

/** Event store in the table `events` (V1__events.sql). */
@Repository
class JdbcEventStore(
    private val jdbcClient: JdbcClient,
    private val jsonMapper: JsonMapper,
    transactionManager: PlatformTransactionManager,
    private val publisher: ApplicationEventPublisher,
) : EventStore {

    private val transaction = TransactionTemplate(transactionManager)

    /** Stores the Events in one transaction and then publishes [EventsAppended], so reactions see committed Events. */
    override fun append(streamId: String, expectedVersion: Long, events: List<NewEvent>): Long {
        val stored = checkNotNull(
            transaction.execute {
                val currentVersion = currentVersion(streamId)
                if (currentVersion != expectedVersion) {
                    throw WrongExpectedVersionException(streamId, expectedVersion, currentVersion)
                }
                var version = expectedVersion
                try {
                    events.map { event ->
                        version++
                        insert(streamId, version, event.type, jsonMapper.writeValueAsString(event.data))
                    }
                } catch (e: DuplicateKeyException) {
                    // A concurrent append managed to write the same version first.
                    throw WrongExpectedVersionException(streamId, expectedVersion, null)
                }
            },
        )
        if (stored.isNotEmpty()) publisher.publishEvent(EventsAppended(stored, replicated = false))
        return expectedVersion + events.size
    }

    override fun appendReplica(event: ReplicatedEvent): Boolean {
        val stored = jdbcClient.sql(
            """
            INSERT INTO events (stream_id, version, type, data, recorded_at)
            VALUES (:streamId, :version, :type, CAST(:data AS jsonb), :recordedAt)
            ON CONFLICT (stream_id, version) DO NOTHING
            RETURNING position, stream_id, version, type, data, recorded_at
            """,
        )
            .param("streamId", event.streamId)
            .param("version", event.version)
            .param("type", event.type)
            .param("data", event.data)
            .param("recordedAt", OffsetDateTime.ofInstant(event.recordedAt, ZoneOffset.UTC))
            .query(ROW_MAPPER)
            .optional()
            .orElse(null) ?: return false
        publisher.publishEvent(EventsAppended(listOf(stored), replicated = true))
        return true
    }

    override fun eventsAfter(position: Long, categories: Collection<String>, limit: Int): List<RecordedEvent> {
        if (categories.isEmpty()) return emptyList()
        return jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE position > :position AND split_part(stream_id, ':', 1) IN (:categories)
            ORDER BY position
            LIMIT :limit
            """,
        )
            .param("position", position)
            .param("categories", categories.distinct())
            .param("limit", limit)
            .query(RAW_ROW_MAPPER)
            .list()
    }

    private fun insert(streamId: String, version: Long, type: String, data: String): RecordedEvent =
        jdbcClient.sql(
            """
            INSERT INTO events (stream_id, version, type, data)
            VALUES (:streamId, :version, :type, CAST(:data AS jsonb))
            RETURNING position, stream_id, version, type, data, recorded_at
            """,
        )
            .param("streamId", streamId)
            .param("version", version)
            .param("type", type)
            .param("data", data)
            .query(ROW_MAPPER)
            .single()

    override fun readStream(streamId: String): List<RecordedEvent> =
        jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE stream_id = :streamId
            ORDER BY version
            """,
        )
            .param("streamId", streamId)
            .query(ROW_MAPPER)
            .list()

    override fun readStreams(streamIds: Collection<String>): Map<String, List<RecordedEvent>> {
        if (streamIds.isEmpty()) return emptyMap()
        val events = jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE stream_id IN (:streamIds)
            ORDER BY stream_id, version
            """,
        )
            .param("streamIds", streamIds.distinct())
            .query(ROW_MAPPER)
            .list()
            .groupBy { it.streamId }
        return streamIds.associateWith { events[it].orEmpty() }
    }

    override fun lastEventOfType(type: String): RecordedEvent? =
        jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE type = :type
            ORDER BY position DESC
            LIMIT 1
            """,
        )
            .param("type", type)
            .query(ROW_MAPPER)
            .optional()
            .orElse(null)

    override fun firstEvent(streamId: String): RecordedEvent? = endOfStream(streamId, "ASC")

    override fun lastEvent(streamId: String): RecordedEvent? = endOfStream(streamId, "DESC")

    override fun lastEventOfTypeWithValue(type: String, path: List<String>, value: String): RecordedEvent? =
        jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE type = :type AND data #>> CAST(:path AS text[]) = :value
            ORDER BY position DESC
            LIMIT 1
            """,
        )
            .param("type", type)
            .param("path", path.joinToString(",", "{", "}"))
            .param("value", value)
            .query(ROW_MAPPER)
            .optional()
            .orElse(null)

    /** The first (ASC) or latest (DESC) Event in the stream. [order] is a constant here in the class, never input. */
    private fun endOfStream(streamId: String, order: String): RecordedEvent? =
        jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE stream_id = :streamId
            ORDER BY version $order
            LIMIT 1
            """,
        )
            .param("streamId", streamId)
            .query(ROW_MAPPER)
            .optional()
            .orElse(null)

    override fun eventsOfType(type: String): List<RecordedEvent> =
        jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE type = :type
            ORDER BY position
            """,
        )
            .param("type", type)
            .query(ROW_MAPPER)
            .list()

    override fun eventsOfTypeWithValue(type: String, path: List<String>, values: Collection<String>): List<RecordedEvent> {
        if (values.isEmpty()) return emptyList()
        return jdbcClient.sql(
            """
            SELECT position, stream_id, version, type, data, recorded_at
            FROM events
            WHERE type = :type AND data #>> CAST(:path AS text[]) IN (:values)
            ORDER BY position
            """,
        )
            .param("type", type)
            .param("path", path.joinToString(",", "{", "}"))
            .param("values", values.distinct())
            .query(ROW_MAPPER)
            .list()
    }

    private fun currentVersion(streamId: String): Long =
        jdbcClient.sql("SELECT COALESCE(MAX(version), 0) FROM events WHERE stream_id = :streamId")
            .param("streamId", streamId)
            .query(Long::class.javaObjectType)
            .single()

    private companion object {
        val ROW_MAPPER = rowMapper(LegacyEvents::upcast)

        /** For the event river: the Events exactly as stored; the receiving app translates old names when it reads them. */
        val RAW_ROW_MAPPER = rowMapper { it }

        fun rowMapper(data: (String) -> String) = RowMapper { rs: ResultSet, _: Int ->
            RecordedEvent(
                position = rs.getLong("position"),
                streamId = rs.getString("stream_id"),
                version = rs.getLong("version"),
                type = rs.getString("type"),
                data = data(rs.getString("data")),
                recordedAt = rs.getObject("recorded_at", OffsetDateTime::class.java).toInstant(),
            )
        }
    }
}
