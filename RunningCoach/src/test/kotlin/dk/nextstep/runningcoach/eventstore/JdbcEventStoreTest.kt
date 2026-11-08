package dk.nextstep.runningcoach.eventstore

import dk.nextstep.runningcoach.IntegrationTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient

class JdbcEventStoreTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var jdbcClient: JdbcClient

    private val streamId = "test:${UUID.randomUUID()}"

    @Test
    fun `Events are read back in the order they were appended`() {
        val version = eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1)), NewEvent("B", mapOf("n" to 2))))

        assertEquals(2L, version)
        assertEquals(listOf("A" to 1L, "B" to 2L), eventStore.readStream(streamId).map { it.type to it.version })
    }

    @Test
    fun `An unknown stream is empty`() {
        assertEquals(emptyList(), eventStore.readStream(streamId))
    }

    @Test
    fun `Several streams are read at once, each in the order it was appended`() {
        val other = "test:${UUID.randomUUID()}"
        val unknown = "test:${UUID.randomUUID()}"
        eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1)), NewEvent("B", mapOf("n" to 2))))
        eventStore.append(other, 0, listOf(NewEvent("C", mapOf("n" to 3))))

        val streams = eventStore.readStreams(listOf(streamId, other, unknown))

        assertEquals(listOf("A", "B"), streams.getValue(streamId).map { it.type })
        assertEquals(listOf("C"), streams.getValue(other).map { it.type })
        assertEquals(emptyList(), streams.getValue(unknown))
        assertEquals(emptyMap(), eventStore.readStreams(emptyList()))
    }

    @Test
    fun `The last event of a type is found across streams`() {
        val type = "T-${UUID.randomUUID()}"
        val other = "test:${UUID.randomUUID()}"
        eventStore.append(streamId, 0, listOf(NewEvent(type, mapOf("n" to 1))))
        eventStore.append(other, 0, listOf(NewEvent(type, mapOf("n" to 2)), NewEvent("Other", mapOf("n" to 3))))

        assertEquals(other to 1L, eventStore.lastEventOfType(type)?.let { it.streamId to it.version })
        assertEquals(null, eventStore.lastEventOfType("T-${UUID.randomUUID()}"))
    }

    @Test
    fun `The first and the last event of a stream are read on their own`() {
        eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1)), NewEvent("B", mapOf("n" to 2)), NewEvent("C", mapOf("n" to 3))))

        assertEquals("A" to 1L, eventStore.firstEvent(streamId)?.let { it.type to it.version })
        assertEquals("C" to 3L, eventStore.lastEvent(streamId)?.let { it.type to it.version })
        assertEquals(null, eventStore.firstEvent("test:${UUID.randomUUID()}"))
        assertEquals(null, eventStore.lastEvent("test:${UUID.randomUUID()}"))
    }

    @Test
    fun `The last event of a type with a value is found across streams`() {
        val type = "T-${UUID.randomUUID()}"
        val other = "test:${UUID.randomUUID()}"
        eventStore.append(streamId, 0, listOf(NewEvent(type, mapOf("athlete" to "a")), NewEvent(type, mapOf("athlete" to "b"))))
        eventStore.append(other, 0, listOf(NewEvent(type, mapOf("athlete" to "a")), NewEvent("Other", mapOf("athlete" to "b"))))

        assertEquals(other to 1L, eventStore.lastEventOfTypeWithValue(type, listOf("athlete"), "a")?.let { it.streamId to it.version })
        assertEquals(streamId to 2L, eventStore.lastEventOfTypeWithValue(type, listOf("athlete"), "b")?.let { it.streamId to it.version })
        assertEquals(null, eventStore.lastEventOfTypeWithValue(type, listOf("athlete"), "c"))
    }

    @Test
    fun `An append with a stale expected version is rejected`() {
        eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1))))

        assertFailsWith<WrongExpectedVersionException> {
            eventStore.append(streamId, 0, listOf(NewEvent("B", mapOf("n" to 2))))
        }
        assertEquals(listOf("A"), eventStore.readStream(streamId).map { it.type })
    }

    @Test
    fun `The database rejects two events with the same version in a stream`() {
        eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1))))

        assertFailsWith<DuplicateKeyException> {
            jdbcClient.sql("INSERT INTO events (stream_id, version, type, data) VALUES (:streamId, 1, 'B', '{}')")
                .param("streamId", streamId)
                .update()
        }
    }

    @Test
    fun `Events cannot be updated or deleted`() {
        eventStore.append(streamId, 0, listOf(NewEvent("A", mapOf("n" to 1))))

        assertFailsWith<DataAccessException> {
            jdbcClient.sql("UPDATE events SET type = 'B' WHERE stream_id = :streamId").param("streamId", streamId).update()
        }
        assertFailsWith<DataAccessException> {
            jdbcClient.sql("DELETE FROM events WHERE stream_id = :streamId").param("streamId", streamId).update()
        }
        assertEquals(listOf("A"), eventStore.readStream(streamId).map { it.type })
    }
}
