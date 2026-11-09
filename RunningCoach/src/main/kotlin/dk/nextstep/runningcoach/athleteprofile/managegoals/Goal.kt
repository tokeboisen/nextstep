package dk.nextstep.runningcoach.athleteprofile.managegoals

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * The distance for the primary goal (CMD-01) and for test races (CMD-02). [km] is the race distance; it is null for
 * [DISTANCE_IN_KM], where the athlete enters the distance, and for [RUN_LONGER], which has no race distance.
 * [label] is the name VIEW-01 and the reasons use.
 */
enum class GoalDistance(val km: BigDecimal?, val label: String) {
    ONE_MILE(BigDecimal("1.609344"), "One mile"),
    FIVE_KM(BigDecimal(5), "5 km"),
    TEN_KM(BigDecimal(10), "10 km"),
    HALF_MARATHON(BigDecimal("21.0975"), "Half marathon"),

    /** "A distance in km entered by the athlete" (CMD-01); the distance is in `distanceInKm`. */
    DISTANCE_IN_KM(null, "Distance in km"),

    /** The default goal "Run longer" without a race distance, which SVC-01 sets when the primary goal is removed (CMD-04). */
    RUN_LONGER(null, "Run longer"),
    ;

    /** A test race is One mile, 5 km, 10 km or Half marathon (CMD-02). */
    val testRace: Boolean get() = km != null

    companion object {
        /** The distances the athlete can choose for the primary goal with CMD-01. "Run longer" is only set by SVC-01. */
        val PRIMARY_GOAL: List<GoalDistance> = listOf(ONE_MILE, FIVE_KM, TEN_KM, HALF_MARATHON, DISTANCE_IN_KM)
    }
}

/**
 * EVT-02 "Primary goal set" from CMD-01 and EVT-05 "Primary goal set" from CMD-04 (same concept, AGG-01 Primary
 * goal: Distance, Date, Plan start, Target time). [distanceInKm] is only filled in for [GoalDistance.DISTANCE_IN_KM].
 * [planStart] is the Monday after the first goal was set, or the one set with CMD-05, and carries over to each new goal. [targetTime] is optional
 * and in seconds.
 */
data class PrimaryGoalSet(
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val planStart: LocalDate,
    val targetTime: Int?,
) {
    /** The goal's race distance in km; null for "Run longer". */
    fun km(): BigDecimal? = distance.km ?: distanceInKm

    companion object {
        const val TYPE = "PrimaryGoalSet"
    }
}

/** EVT-03 "Test races planned" (AGG-02 Test races (many): Distance, Date): all planned test races sorted by date. */
data class TestRacesPlanned(val testRaces: List<TestRace>) {
    companion object {
        const val TYPE = "TestRacesPlanned"
    }
}

/** EVT-06 "Plan start set" (AGG-04 Plan start): the Monday the training plan starts, chosen by the athlete with CMD-05. */
data class PlanStartSet(val planStart: LocalDate) {
    companion object {
        const val TYPE = "PlanStartSet"
    }
}

/** A test race (AGG-02). */
data class TestRace(val distance: GoalDistance, val date: LocalDate)

/** EVT-04 "Primary goal removed" (AGG-03 Primary goal): the primary goal that was removed. */
data class PrimaryGoalRemoved(val distance: GoalDistance, val distanceInKm: BigDecimal?, val date: LocalDate) {
    companion object {
        const val TYPE = "PrimaryGoalRemoved"
    }
}

/**
 * The athlete's Goal rebuilt from the stream `goal:<username>`. AGG-01 to AGG-03 are the same concept, Goal in Athlete
 * Profile, and therefore share a stream. [primaryGoal] is null until the first goal is set, and between EVT-04 and EVT-05.
 * [planStart] is kept, also when the primary goal is removed or replaced, until the athlete sets it with CMD-05 (EVT-06).
 */
data class Goal(
    val version: Long,
    /** AGG-01: the primary goal from the latest EVT-02/EVT-05. */
    val primaryGoal: PrimaryGoalSet?,
    val planStart: LocalDate?,
    /** AGG-02: the test races from the latest EVT-03, sorted by date. */
    val testRaces: List<TestRace>,
)

/** Goals in the event store, one stream per athlete. */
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
                PlanStartSet.TYPE -> goal.copy(planStart = jsonMapper.readValue(event.data, PlanStartSet::class.java).planStart)
                else -> goal
            }.copy(version = event.version)
        }

    /** Stores [event] with the type [type] on top of [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "goal:${athlete.username}"
    }
}
