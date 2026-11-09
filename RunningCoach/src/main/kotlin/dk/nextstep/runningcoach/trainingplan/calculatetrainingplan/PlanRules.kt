package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md
// The rules and parameters are in TrainingParadigme/Plan-rules.md.

/**
 * The parameters in Plan-rules.md (`P-xx`). Parameters awaiting a decision have the proposed value, so they can be
 * changed in one place once they are decided.
 */
object PlanRules {

    /** P-01: load weeks per block. A block is P-01 load weeks + one deload week (R-11). */
    const val LOAD_WEEKS_PER_BLOCK = 3

    /** The weeks in a block. */
    const val WEEKS_PER_BLOCK = LOAD_WEEKS_PER_BLOCK + 1

    /**
     * P-02: the sharpening is the last 2 blocks when the plan is at least this many weeks, otherwise the last block (the
     * proposal in Plan-rules.md, open decision 1: follow the paradigm's 6–8 weeks).
     */
    const val SHARPENING_TWO_BLOCKS_FROM_WEEKS = 12

    /** P-10: largest increase in weekly volume per week. */
    const val MAX_WEEKLY_INCREASE = 0.10

    /** P-12: reduction in a deload week. */
    const val DELOAD_REDUCTION = 0.20

    /** P-13: cap on weekly volume relative to the start volume. */
    const val MAX_VOLUME_FACTOR = 1.4

    /** P-14: the race week's volume relative to the largest week. */
    const val RACE_WEEK_SHARE = 0.75

    /** P-20: the long run's share of weekly volume (the middle of 25–30 %). */
    const val LONG_RUN_SHARE = 0.275

    /** The long run increases by at most 1 km per load week (R-41, Training-LongRun.md, Dosing). */
    const val LONG_RUN_MAX_INCREASE_KM = 1

    /** The variant Short of the long run: ~75 % of the latest long run (Training-LongRun.md). */
    const val SHORT_LONG_RUN_SHARE = 0.75

    /** P-21: minimum distance for an easy workout in km. */
    const val MIN_EASY_KM = 3

    /** P-30: maximum share of threshold work per workout of weekly volume. */
    const val MAX_THRESHOLD_SHARE = 0.10

    /** P-50: minimum share of the week's km below LT1 (open decision 5; the proposal is 80 %). */
    const val MIN_SHARE_BELOW_LT1 = 0.80

    /** P-51: minimum number of workouts with strides per week. */
    const val MIN_STRIDES_PER_WEEK = 2

    /** P-16: the share of the planned volume below which the plan adapts (R-27). */
    val ADAPT_SHARE = BigDecimal("0.80")

    /** P-17: complete weeks in a row below P-16 before the plan adapts (R-27). */
    const val ADAPT_WEEKS = 2

    /** K-07: the long run is kept under 2 hours (Training-Paradigme.md, Long run). */
    const val MAX_LONG_RUN_MINUTES = 120

    /** P-15: cap on the long run per distance group in km (open decision 3; the proposed values). Null: no cap. */
    fun longRunCapKm(distance: GoalDistance, km: Double?): Int? = when (GoalDistance.group(distance, km)) {
        GoalDistance.ONE_MILE, GoalDistance.FIVE_KM -> 14
        GoalDistance.TEN_KM -> 16
        GoalDistance.HALF_MARATHON -> 20
        GoalDistance.MARATHON -> 32
        GoalDistance.ULTRA -> 35
        else -> null
    }

    /** Recovery days right after a race, and the day after the race on which the first quality workout may come at the earliest (R-71). */
    data class Recovery(val recoveryDays: Int, val firstQualityDay: Int)

    /**
     * The table in Training-Recovery.md, Dosing, by the race's distance group (Training-Race.md); a distance in km follows
     * its group. "Run longer" is not a race and gives null.
     */
    fun recovery(distance: GoalDistance, km: Double?): Recovery? = when (GoalDistance.group(distance, km)) {
        GoalDistance.ONE_MILE -> Recovery(1, 3)
        GoalDistance.FIVE_KM -> Recovery(2, 4)
        GoalDistance.TEN_KM -> Recovery(3, 5)
        GoalDistance.HALF_MARATHON -> Recovery(5, 8)
        GoalDistance.MARATHON -> Recovery(7, 15)
        GoalDistance.ULTRA -> Recovery(10, 22)
        else -> null
    }
}
