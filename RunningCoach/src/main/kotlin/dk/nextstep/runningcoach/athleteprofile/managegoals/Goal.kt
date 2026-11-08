package dk.nextstep.runningcoach.athleteprofile.managegoals

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Distancen for det primære mål (CMD-01) og for testløb (CMD-02). [km] er løbsdistancen; den er null for
 * [DISTANCE_IN_KM], hvor atleten selv taster distancen, og for [RUN_LONGER], som ikke har nogen løbsdistance.
 * [label] er navnet, som VIEW-01 og begrundelserne bruger.
 */
enum class GoalDistance(val km: BigDecimal?, val label: String) {
    ONE_MILE(BigDecimal("1.609344"), "One mile"),
    FIVE_KM(BigDecimal(5), "5 km"),
    TEN_KM(BigDecimal(10), "10 km"),
    HALF_MARATHON(BigDecimal("21.0975"), "Half marathon"),

    /** "A distance in km entered by the athlete" (CMD-01); distancen står i `distanceInKm`. */
    DISTANCE_IN_KM(null, "Distance in km"),

    /** Standardmålet "Run longer" uden løbsdistance, som SVC-01 sætter, når det primære mål fjernes (CMD-04). */
    RUN_LONGER(null, "Run longer"),
    ;

    /** Et testløb er One mile, 5 km, 10 km eller Half marathon (CMD-02). */
    val testRace: Boolean get() = km != null

    companion object {
        /** Distancerne, atleten kan vælge til det primære mål med CMD-01. "Run longer" sættes kun af SVC-01. */
        val PRIMARY_GOAL: List<GoalDistance> = listOf(ONE_MILE, FIVE_KM, TEN_KM, HALF_MARATHON, DISTANCE_IN_KM)
    }
}

/**
 * EVT-02 "Primary goal set" fra CMD-01 og EVT-05 "Primary goal set" fra CMD-04 (samme concept, AGG-01 Primary
 * goal: Distance, Date, Plan start, Target time). [distanceInKm] er kun udfyldt for [GoalDistance.DISTANCE_IN_KM].
 * [planStart] er mandagen efter, at det første mål blev sat, og følger med hvert nyt mål. [targetTime] er valgfri og
 * i sekunder.
 */
data class PrimaryGoalSet(
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val planStart: LocalDate,
    val targetTime: Int?,
) {
    /** Målets løbsdistance i km; null for "Run longer". */
    fun km(): BigDecimal? = distance.km ?: distanceInKm

    companion object {
        const val TYPE = "PrimaryGoalSet"
    }
}

/** EVT-03 "Test races planned" (AGG-02 Test races (many): Distance, Date): alle planlagte testløb sorteret efter dato. */
data class TestRacesPlanned(val testRaces: List<TestRace>) {
    companion object {
        const val TYPE = "TestRacesPlanned"
    }
}

/** Et testløb (AGG-02). */
data class TestRace(val distance: GoalDistance, val date: LocalDate)

/** EVT-04 "Primary goal removed" (AGG-03 Primary goal): det primære mål, der blev fjernet. */
data class PrimaryGoalRemoved(val distance: GoalDistance, val distanceInKm: BigDecimal?, val date: LocalDate) {
    companion object {
        const val TYPE = "PrimaryGoalRemoved"
    }
}

/**
 * Atletens Goal genopbygget fra streamen `goal:<username>`. AGG-01 til AGG-03 er samme concept, Goal i Athlete
 * Profile, og deler derfor stream. [primaryGoal] er null, før det første mål er sat, og mellem EVT-04 og EVT-05.
 * [planStart] bevares, også når det primære mål fjernes eller udskiftes.
 */
data class Goal(
    val version: Long,
    /** AGG-01: det primære mål fra seneste EVT-02/EVT-05. */
    val primaryGoal: PrimaryGoalSet?,
    val planStart: LocalDate?,
    /** AGG-02: testløbene fra seneste EVT-03, sorteret efter dato. */
    val testRaces: List<TestRace>,
)

/** Goals i event store, én stream pr. atlet. */
@Component
class Goals(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(athlete: Athlete): Goal =
        eventStore.readStream(streamId(athlete)).fold(Goal(0L, null, null, emptyList())) { goal, event ->
            when (event.type) {
                PrimaryGoalSet.TYPE -> jsonMapper.readValue(event.data, PrimaryGoalSet::class.java)
                    .let { goal.copy(primaryGoal = it, planStart = it.planStart) }
                TestRacesPlanned.TYPE ->
                    goal.copy(testRaces = jsonMapper.readValue(event.data, TestRacesPlanned::class.java).testRaces)
                PrimaryGoalRemoved.TYPE -> goal.copy(primaryGoal = null)
                else -> goal
            }.copy(version = event.version)
        }

    /** Gemmer [event] med typen [type] oven på [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "goal:${athlete.username}"
    }
}
