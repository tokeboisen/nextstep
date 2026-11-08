package dk.nextstep.runningcoach.eventstore

import java.time.Instant

/** Et Event, der skal gemmes. [data] serialiseres som JSON. */
data class NewEvent(val type: String, val data: Any)

/** Et gemt Event. [data] er JSON, som det står i tabellen. */
data class RecordedEvent(
    val position: Long,
    val streamId: String,
    val version: Long,
    val type: String,
    val data: String,
    val recordedAt: Instant,
)

/** Streamen har ikke den forventede version, fordi en anden har skrevet til den i mellemtiden. */
class WrongExpectedVersionException(streamId: String, expectedVersion: Long, actualVersion: Long?) :
    RuntimeException(
        "Stream '$streamId' forventedes at have version $expectedVersion" +
            (actualVersion?.let { ", men har version $it" } ?: ", men en anden skrev til den samtidig"),
    )

interface EventStore {
    /**
     * Tilføjer [events] til streamen og returnerer streamens nye version.
     * [expectedVersion] er streamens version, da den blev læst; 0 for en ny stream.
     */
    fun append(streamId: String, expectedVersion: Long, events: List<NewEvent>): Long

    /** Streamens events i den rækkefølge, de blev gemt. En ukendt stream er tom. */
    fun readStream(streamId: String): List<RecordedEvent>

    /**
     * Flere streams på én gang, f.eks. alle workouts i en training plan. Hver stream har sine events i den
     * rækkefølge, de blev gemt; en ukendt stream er tom.
     */
    fun readStreams(streamIds: Collection<String>): Map<String, List<RecordedEvent>>

    /** Det senest gemte Event af typen [type] på tværs af alle streams, eller null, hvis der ikke er nogen. */
    fun lastEventOfType(type: String): RecordedEvent?

    /** Streamens første Event (version 1), eller null, hvis streamen er tom. */
    fun firstEvent(streamId: String): RecordedEvent?

    /** Streamens seneste Event, eller null, hvis streamen er tom. Læser kun den ene række. */
    fun lastEvent(streamId: String): RecordedEvent?

    /**
     * Det senest gemte Event af typen [type] på tværs af alle streams, hvor JSON-feltet på stien [path] har [value] som
     * tekst, eller null, hvis der ikke er noget.
     */
    fun lastEventOfTypeWithValue(type: String, path: List<String>, value: String): RecordedEvent?

    /**
     * Events af typen [type] på tværs af alle streams, hvor JSON-feltet på stien [path] (f.eks. `["completedActivity",
     * "garminActivityId"]`) har en af [values] som tekst, i den rækkefølge, de blev gemt.
     */
    fun eventsOfTypeWithValue(type: String, path: List<String>, values: Collection<String>): List<RecordedEvent>
}
