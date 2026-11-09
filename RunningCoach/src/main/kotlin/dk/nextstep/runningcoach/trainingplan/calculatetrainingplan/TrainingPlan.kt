package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * AGG-03 "Training plan" with its workouts (AGG-02 "Workout"), which EVT-02 "Training plan updated" records.
 *
 * [id] is the field Training plan on each workout. [primaryGoal] is the athlete's primary goal (Manage goals, Feature-006)
 * that SVC-01 "Training plan engine" last calculated the training plan from.
 */
data class TrainingPlan(
    val id: String,
    /** Primary goal (CMD-02). */
    val primaryGoal: PrimaryGoal? = null,
    /** Start: Monday of week 1. */
    val start: LocalDate,
    val blocks: List<Block>,
    val weeks: List<Week>,
    /** Footnote: the text below the week in the filter Week. */
    val footnote: String? = null,
    /** Closing message: shown in the filter Today when the training plan is completed. */
    val closingMessage: ClosingMessage? = null,
    /** AGG-02 "Workout": all workouts in the training plan. Each has its own ID (Feature-003). */
    val workouts: List<Workout>,
    /** Quality report: the result of the paradigm checks (Plan-rules.md, R-110). */
    val qualityReport: QualityReport? = null,
    /** The locked start volume in km (R-20); null in plans from before it was locked, where week 1's volume is used. */
    val startVolume: Int? = null,
    /** When the athlete entered the weekly distance the start volume comes from (Feature-002 EVT-03); null if never. */
    val startVolumeEnteredAt: java.time.Instant? = null,
) {
    /** The last day of the training plan: Sunday of the last week. (A function, so it is not stored in EVT-02.) */
    fun end(): LocalDate = start.plusDays(weeks.size * 7L - 1)

    fun dateOf(week: Int, day: Int): LocalDate = start.plusDays((week - 1) * 7L + day)

    /** The day's number from Start (0 = Monday of week 1); negative before Start. */
    fun dayIndex(date: LocalDate): Long = ChronoUnit.DAYS.between(start, date)

    fun workout(id: String): Workout? = workouts.firstOrNull { it.id == id }

    /**
     * The workout on a day. Feature-003 allows several workouts on a day, but the filters Week and Workout in
     * Feature-004 show one per day (route #/workout/<week>/<day>), so the first is used.
     */
    fun workoutOn(week: Int, day: Int): Workout? = workouts.firstOrNull { it.week == week && it.day == day }
}

/**
 * AGG-03's Primary goal: the goal from Manage goals (Feature-006 AGG-01) that the training plan is calculated from.
 * Distance, [distanceInKm] (only for a distance in km) and Date. Target time is not included: it is never used for paces
 * (Feature-006).
 */
data class PrimaryGoal(val distance: GoalDistance, val distanceInKm: BigDecimal? = null, val date: LocalDate)

/** Blocks › Number and Blocks › Name. */
data class Block(val number: Int, val name: String)

/**
 * Weeks › Number, Block, Phase, Role, Volume (km), Deload, Race and Label (Plan-rules.md). [phase] and [role] are null
 * in training plans from before version 31.
 */
data class Week(
    val number: Int,
    val block: Int,
    val volume: BigDecimal? = null,
    val deload: Boolean = false,
    val race: Boolean = false,
    val label: String? = null,
    val phase: Phase? = null,
    val role: WeekRole? = null,
)

/** Weeks › Phase: general phase or sharpening (Plan-rules.md, R-14). */
enum class Phase { GENERAL, SHARPENING }

/** Weeks › Role: the week's role (Plan-rules.md, Concepts), which the variants are chosen by (R-52). */
enum class WeekRole { RUN_IN, LOAD_1, LOAD_2, LOAD_3, DELOAD, RACE_WEEK }

/** Closing message: heading and text. */
data class ClosingMessage(val title: String, val text: String)

/**
 * AGG-02 "Workout" (Feature-003): what the athlete runs on a day, with the steps of its activity structure.
 *
 * [id] is the workout's own ID (Feature-003: "Each workout has its own ID"). Completion belongs to the ID
 * (Feature-004), so it survives a recalculation of the training plan.
 */
data class Workout(
    val id: String,
    val week: Int,
    /** The day of the week from 0 (Monday) to 6 (Sunday). */
    val day: Int,
    val type: WorkoutType,
    val title: String,
    val level: String? = null,
    val purpose: String,
    val summary: String,
    /** Total time in minutes; empty for a race, which has a target time instead. */
    val totalTime: Int? = null,
    /** Target time for a race, e.g. "~21:15" (Feature-004: "target time for a race"). */
    val targetTime: String? = null,
    /** Distance in km. */
    val distance: BigDecimal? = null,
    val pace: String,
    val hr: String,
    val controlRules: List<String> = emptyList(),
    val splits: Splits? = null,
    val structureNote: String? = null,
    val steps: List<Step>,
    /** Definition: the definition file the workout is built from (e.g. "Training-Pyramid.md"). */
    val definition: String? = null,
    /** Variant: the variant in the definition file's table (e.g. "2-4-6-4-2"). */
    val variant: String? = null,
) {
    /**
     * Number of Activity steps: a step in a repeat is counted once, not once per repetition
     * (Feature-004, VIEW-01). (A function, so it is not stored in EVT-02.)
     */
    fun activitySteps(): Int = steps.sumOf { step -> step.steps?.size ?: 1 }
}

/**
 * The workout types in Feature-004: Speed, Threshold, Tempo, Long run, Easy, Test race, Race and Recovery.
 * No strength training (Feature-003/Feature-004: "running only").
 */
enum class WorkoutType { SPEED, THRESHOLD, TEMPO, LONG_RUN, EASY, TEST_RACE, RACE, RECOVERY }

/** Splits: heading and rows with distance and time. */
data class Splits(val label: String, val rows: List<Split>)

data class Split(val distance: String, val time: String)

/**
 * Steps › Number, Kind, Duration, Repeat, Zone, target, Pace, HR and Note.
 *
 * A step is either a single activity step (kind, duration, pace, hr and target) or a repeat
 * ([repeat] times [steps]). A repeat never contains another repeat.
 * [number] is the step's number in the activity structure; steps inside a repeat have no number.
 */
data class Step(
    val number: Int? = null,
    val kind: StepKind? = null,
    /** Duration as time ("15:00") or distance ("400 m"). */
    val duration: String? = null,
    val repeat: Int? = null,
    val zone: String? = null,
    val target: StepTarget? = null,
    val pace: String? = null,
    val hr: String? = null,
    val note: String? = null,
    val steps: List<Step>? = null,
)

/** The activity steps' kinds: Warm-up, Run, Recovery, Rest and Cool-down (Feature-004). */
enum class StepKind { WARM_UP, RUN, RECOVERY, REST, COOL_DOWN }

/** The field that is the target; the other is a check. NONE: neither pace nor HR can be the target. */
enum class StepTarget { PACE, HR, NONE }
