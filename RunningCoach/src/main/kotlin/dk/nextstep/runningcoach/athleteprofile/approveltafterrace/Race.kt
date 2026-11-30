package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context Athlete Profile, use case "Approve LT after race":
// ProducktOwner/features/Feature-007-approve-lt-after-race.md

/**
 * A race: a test race or the primary goal from Feature-006 "Manage goals", identified by distance and date. Two races
 * never have the same date (Feature-006: at least 28 days between test races and from the last test race to the goal).
 * [distanceInKm] is only filled in for a primary goal with a distance in km ([GoalDistance.DISTANCE_IN_KM]).
 */
data class RaceReference(val distance: GoalDistance, val distanceInKm: BigDecimal?, val date: LocalDate) {
    /** The race's distance in km. */
    fun km(): BigDecimal = distance.km ?: checkNotNull(distanceInKm) { "A race with a distance in km has the distance" }
}

/**
 * EVT-01 "Race result recorded" (AGG-01 Race: Distance, Date, Finishing time, Average HR). [finishingTime] is in
 * seconds. [averageHr] is optional; without it only LT pace is proposed (CMD-02).
 */
data class RaceResultRecorded(
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val finishingTime: Int,
    val averageHr: Int?,
) {
    fun race(): RaceReference = RaceReference(distance, distanceInKm, date)

    companion object {
        const val TYPE = "RaceResultRecorded"
    }
}

/**
 * The athlete's races with a result (AGG-01 Race) rebuilt from the stream `race:<username>`. Race is a different concept
 * from Athlete and Goal and therefore has its own stream.
 */
data class Races(val version: Long, val results: List<RaceResultRecorded>) {
    /** The result for [race], or null if none has been recorded. */
    fun result(race: RaceReference): RaceResultRecorded? = results.lastOrNull { it.race() == race }
}

/** AGG-01 Race in the event store, one stream per athlete. */
@Component
@Profile(Apps.ATHLETE)
class RaceResults(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(athlete: Athlete): Races =
        eventStore.readStream(streamId(athlete)).fold(Races(0L, emptyList())) { races, event ->
            when (event.type) {
                RaceResultRecorded.TYPE ->
                    races.copy(results = races.results + jsonMapper.readValue(event.data, RaceResultRecorded::class.java))
                else -> races
            }.copy(version = event.version)
        }

    /** Stores [event] with the type [type] on top of [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "race:${athlete.username}"
    }
}
