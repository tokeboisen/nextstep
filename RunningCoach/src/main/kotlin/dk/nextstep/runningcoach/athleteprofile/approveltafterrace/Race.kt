package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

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
 * Et løb: et testløb eller det primære mål fra Feature-006 "Manage goals", kendt på distance og dato. To løb har aldrig
 * samme dato (Feature-006: mindst 28 dage mellem testløb og fra det sidste testløb til målet). [distanceInKm] er kun
 * udfyldt for et primært mål med en distance i km ([GoalDistance.DISTANCE_IN_KM]).
 */
data class RaceReference(val distance: GoalDistance, val distanceInKm: BigDecimal?, val date: LocalDate) {
    /** Løbets distance i km. */
    fun km(): BigDecimal = distance.km ?: checkNotNull(distanceInKm) { "Et løb med en distance i km har distancen" }
}

/**
 * EVT-01 "Race result recorded" (AGG-01 Race: Distance, Date, Finishing time, Average HR). [finishingTime] er i
 * sekunder. [averageHr] er valgfri; uden den foreslås kun LT pace (CMD-02).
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
 * Atletens løb med resultat (AGG-01 Race) genopbygget fra streamen `race:<username>`. Race er et andet concept end
 * Athlete og Goal og har derfor sin egen stream.
 */
data class Races(val version: Long, val results: List<RaceResultRecorded>) {
    /** Resultatet for [race], eller null, hvis der ikke er registreret et. */
    fun result(race: RaceReference): RaceResultRecorded? = results.lastOrNull { it.race() == race }
}

/** AGG-01 Race i event store, én stream pr. atlet. */
@Component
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

    /** Gemmer [event] med typen [type] oven på [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "race:${athlete.username}"
    }
}
