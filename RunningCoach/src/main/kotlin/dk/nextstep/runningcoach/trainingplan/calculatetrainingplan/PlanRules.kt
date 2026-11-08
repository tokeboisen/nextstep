package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import java.time.DayOfWeek

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md
// Reglerne og parametrene står i TrainingParadigme/Plan-regler.md.

/**
 * Parametrene i Plan-regler.md (`P-xx`). Parametre, der venter på en beslutning, har den foreslåede værdi, så de kan
 * ændres ét sted, når de er besluttet.
 */
object PlanRules {

    /** P-01: belastningsuger pr. blok. En blok er P-01 belastningsuger + én deload-uge (R-11). */
    const val LOAD_WEEKS_PER_BLOCK = 3

    /** Ugerne i en blok. */
    const val WEEKS_PER_BLOCK = LOAD_WEEKS_PER_BLOCK + 1

    /**
     * P-02: skarpningen er de sidste 2 blokke, når planen er mindst så mange uger, ellers den sidste blok (forslaget i
     * Plan-regler.md, åben beslutning 1: følg paradigmets 6–8 uger).
     */
    const val SHARPENING_TWO_BLOCKS_FROM_WEEKS = 12

    /** P-10: største stigning i ugevolumen pr. uge. */
    const val MAX_WEEKLY_INCREASE = 0.10

    /** P-12: reduktion i en deload-uge. */
    const val DELOAD_REDUCTION = 0.20

    /** P-13: loft for ugevolumen i forhold til startvolumen. */
    const val MAX_VOLUME_FACTOR = 1.4

    /** P-14: race-ugens volumen i forhold til den største uge. */
    const val RACE_WEEK_SHARE = 0.75

    /** P-20: long runs andel af ugevolumen (midten af 25–30 %). */
    const val LONG_RUN_SHARE = 0.275

    /** Long run øges højst 1 km pr. belastningsuge (R-41, Training-LongRun.md, Dosering). */
    const val LONG_RUN_MAX_INCREASE_KM = 1

    /** Varianten Kort af long run: ~75 % af seneste long run (Training-LongRun.md). */
    const val SHORT_LONG_RUN_SHARE = 0.75

    /** P-21: mindste distance for et easy-pas i km. */
    const val MIN_EASY_KM = 3

    /** P-30: højeste andel threshold-arbejde pr. pas af ugevolumen. */
    const val MAX_THRESHOLD_SHARE = 0.10

    /** P-50: mindste andel af ugens km under LT1 (åben beslutning 5; forslaget 80 %). */
    const val MIN_SHARE_BELOW_LT1 = 0.80

    /** P-51: mindste antal pas med strides pr. uge. */
    const val MIN_STRIDES_PER_WEEK = 2

    /** K-07: long run holdes under 2 timer (Training-Paradigme.md, Long run). */
    const val MAX_LONG_RUN_MINUTES = 120

    /** Startvolumen, når atleten ikke har sat en ugentlig distance (Feature-002); planen får en note. */
    const val DEFAULT_WEEKLY_KM = 20

    /** P-15: loft for long run pr. distance i km (åben beslutning 3; de foreslåede værdier). Null: intet loft. */
    fun longRunCapKm(distance: GoalDistance?): Int? = when (distance) {
        GoalDistance.ONE_MILE, GoalDistance.FIVE_KM -> 14
        GoalDistance.TEN_KM -> 16
        GoalDistance.HALF_MARATHON -> 20
        else -> null
    }

    /**
     * Ugen, når atleten ikke har sat tilgængelige dage (Feature-002 CMD-03): ugestrukturen fra 5k-2026 (mandag og fredag
     * recovery, tirsdag speed, onsdag og søndag easy, torsdag threshold/tempo og lørdag long run). Planen får en note.
     */
    val DEFAULT_WEEK: List<AvailableDay> = listOf(
        AvailableDay(DayOfWeek.MONDAY, TrainingFocus.RECOVERY, false),
        AvailableDay(DayOfWeek.TUESDAY, TrainingFocus.SPEED, false),
        AvailableDay(DayOfWeek.WEDNESDAY, TrainingFocus.EASY_RUN, false),
        AvailableDay(DayOfWeek.THURSDAY, TrainingFocus.THRESHOLD_TEMPO, false),
        AvailableDay(DayOfWeek.FRIDAY, TrainingFocus.RECOVERY, false),
        AvailableDay(DayOfWeek.SATURDAY, TrainingFocus.LONG_RUN, false),
        AvailableDay(DayOfWeek.SUNDAY, TrainingFocus.EASY_RUN, false),
    )
}
