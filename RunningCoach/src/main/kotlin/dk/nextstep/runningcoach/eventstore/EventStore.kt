package dk.nextstep.runningcoach.eventstore

import java.time.Instant

/** An Event to be stored. [data] is serialised as JSON. */
data class NewEvent(val type: String, val data: Any)

/** A stored Event. [data] is JSON as it is in the table. */
data class RecordedEvent(
    val position: Long,
    val streamId: String,
    val version: Long,
    val type: String,
    val data: String,
    val recordedAt: Instant,
)

/** The stream does not have the expected version, because someone else has written to it in the meantime. */
class WrongExpectedVersionException(streamId: String, expectedVersion: Long, actualVersion: Long?) :
    RuntimeException(
        "Stream '$streamId' was expected to have version $expectedVersion" +
            (actualVersion?.let { ", but has version $it" } ?: ", but someone else wrote to it at the same time"),
    )

interface EventStore {
    /**
     * Appends [events] to the stream and returns the stream's new version.
     * [expectedVersion] is the stream's version when it was read; 0 for a new stream.
     */
    fun append(streamId: String, expectedVersion: Long, events: List<NewEvent>): Long

    /** The stream's events in the order they were stored. An unknown stream is empty. */
    fun readStream(streamId: String): List<RecordedEvent>

    /**
     * Several streams at once, e.g. all workouts in a training plan. Each stream has its events in the
     * order they were stored; an unknown stream is empty.
     */
    fun readStreams(streamIds: Collection<String>): Map<String, List<RecordedEvent>>

    /** The most recently stored Event of type [type] across all streams, or null if there is none. */
    fun lastEventOfType(type: String): RecordedEvent?

    /** All Events of type [type] across all streams, in the order they were stored. */
    fun eventsOfType(type: String): List<RecordedEvent>

    /** The stream's first Event (version 1), or null if the stream is empty. */
    fun firstEvent(streamId: String): RecordedEvent?

    /** The stream's latest Event, or null if the stream is empty. Reads only that one row. */
    fun lastEvent(streamId: String): RecordedEvent?

    /**
     * The most recently stored Event of type [type] across all streams where the JSON field at the path [path] has [value]
     * as text, or null if there is none.
     */
    fun lastEventOfTypeWithValue(type: String, path: List<String>, value: String): RecordedEvent?

    /**
     * Events of type [type] across all streams where the JSON field at the path [path] (e.g. `["completedActivity",
     * "garminActivityId"]`) has one of [values] as text, in the order they were stored.
     */
    fun eventsOfTypeWithValue(type: String, path: List<String>, values: Collection<String>): List<RecordedEvent>

    /**
     * Stores an Event that another NextStep app owns, as it arrived on the event river: same stream, version, type and
     * time. Returns false when the store already has it (the river may deliver an Event more than once).
     */
    fun appendReplica(event: ReplicatedEvent): Boolean

    /** The Events after [position] in streams of the [categories] (the part of the stream ID before ':'), oldest first. */
    fun eventsAfter(position: Long, categories: Collection<String>, limit: Int): List<RecordedEvent>
}

/** An Event from another NextStep app, as the event river delivers it. [data] is the Event's JSON. */
data class ReplicatedEvent(val streamId: String, val version: Long, val type: String, val data: String, val recordedAt: Instant)

/**
 * Published inside the app after Events have been stored – the app's own (with [EventStore.append]) or another app's
 * ([EventStore.appendReplica], [replicated] = true) – so the app's Application Services can react. It is published
 * after the Events are committed.
 */
data class EventsAppended(val events: List<RecordedEvent>, val replicated: Boolean) {
    val streamId: String get() = events.first().streamId
    val category: String get() = category(streamId)
}

/** The stream's category: the part of the stream ID before ':', e.g. "goal" for "goal:runner@example.com". */
fun category(streamId: String): String = streamId.substringBefore(':')

