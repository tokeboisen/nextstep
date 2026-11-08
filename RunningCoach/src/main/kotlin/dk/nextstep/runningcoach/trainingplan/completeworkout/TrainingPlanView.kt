package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Block
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.ClosingMessage
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.GarminTarget
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Phase
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.QualityReport
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Splits
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WeekRole
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service

/**
 * Det, VIEW-01/VIEW-03 "Training plan" viser: training planen med uger, dage og workouts, hver workouts
 * gemte completion (og Completed activity til VIEW-05/VIEW-06) og filteret Today for en given dato.
 * Teksterne laves i web-appen; her er kun data og de beregninger, Feature-004 beskriver.
 */
data class TrainingPlanView(
    val id: String,
    val start: LocalDate,
    val end: LocalDate,
    val blocks: List<Block>,
    val footnote: String?,
    val closingMessage: ClosingMessage?,
    val weeks: List<WeekView>,
    val today: TodayView,
    /** Kvalitetsrapporten fra Feature-003 (Plan-regler.md, R-110); null, før motoren har beregnet planen. */
    val qualityReport: QualityReport? = null,
)

/**
 * En uge i filteret Week. [runningTime] (minutter) lægger total time sammen for ugens workouts uden
 * morning runs og uden workouts uden total time. [completed]/[workouts] tæller alle ugens workouts, også
 * morning runs. [previousWeek] og [nextWeek] er null i første og sidste uge, hvor ‹ og › er slået fra.
 */
data class WeekView(
    val number: Int,
    val block: Int,
    val blockName: String?,
    val volume: BigDecimal?,
    val deload: Boolean,
    val race: Boolean,
    val label: String?,
    /** Fase og rolle (Plan-regler.md); null i den importerede 5k-2026. */
    val phase: Phase?,
    val role: WeekRole?,
    val monday: LocalDate,
    val sunday: LocalDate,
    val runningTime: Int,
    val morningRuns: Int,
    val completed: Int,
    val workouts: Int,
    val previousWeek: Int?,
    val nextWeek: Int?,
    val days: List<DayView>,
)

/** En dag i ugen, mandag (0) til søndag (6). En dag uden workout vises som "Rest". */
data class DayView(val day: Int, val date: LocalDate, val workout: WorkoutView?)

/**
 * AGG-02 Workout med sin gemte completion (AGG-01's felt Completed) og evt. Completed activity: [completedActivity] er
 * AGG-04, som atleten har tastet (VIEW-06), og [garminActivity] er AGG-03 fra Garmin Connect (VIEW-04).
 */
data class WorkoutView(
    val id: String,
    val week: Int,
    val day: Int,
    val date: LocalDate,
    val type: WorkoutType,
    val title: String,
    val level: String?,
    val purpose: String,
    val summary: String,
    val totalTime: Int?,
    val targetTime: String?,
    val distance: BigDecimal?,
    val pace: String,
    val hr: String,
    val controlRules: List<String>,
    val splits: Splits?,
    val garminNote: String?,
    val garminSteps: Int,
    val steps: List<StepView>,
    val completed: Boolean,
    val completedActivity: CompletedActivity?,
    val garminActivity: GarminCompletedActivity?,
)

/** Et Garmin-trin. [garminPace] er Garmin-intervallet, når pace er målet og er et tal eller et interval. */
data class StepView(
    val number: Int?,
    val kind: StepKind?,
    val duration: String?,
    val repeat: Int?,
    val zone: String?,
    val garminTarget: GarminTarget?,
    val pace: String?,
    val garminPace: String?,
    val hr: String?,
    val note: String?,
    val steps: List<StepView>?,
)

/** Hvad filteret Today viser på en dato (VIEW-01). */
enum class TodayFilter {
    /** Dagen har en workout, også hvis det kun er en morning run: den vises med kickeren "Today". */
    WORKOUT,

    /** Hviledag: "<day date>: rest" og næste workout, der ikke er en morning run ("Next workout"). */
    REST,

    /** Før training planen starter: "<day date>: before start" og første workout ("Next workout"). */
    BEFORE_START,

    /** Ingen workout ud over morning runs er tilbage: "Training plan completed" og Closing message. */
    COMPLETED,
}

/**
 * Filteret Today for [date]. [week]/[day] er den workout, der vises (dagens eller den næste); null, når
 * training planen er gennemført. [currentWeek] er ugen med datoen, begrænset til første og sidste uge.
 */
data class TodayView(val date: LocalDate, val filter: TodayFilter, val week: Int?, val day: Int?, val currentWeek: Int)

@Service
class TrainingPlanViews(
    private val trainingPlans: TrainingPlans,
    private val completeWorkoutService: CompleteWorkoutService,
) {

    /** Atletens aktuelle training plan (Feature-001: den importerede 5k-2026, indtil motoren bygger en ny). */
    fun current(date: LocalDate): TrainingPlanView? = trainingPlans.current()?.let { view(it, date) }

    fun find(trainingPlan: String, date: LocalDate): TrainingPlanView? = trainingPlans.find(trainingPlan)?.let { view(it, date) }

    private fun view(plan: TrainingPlan, date: LocalDate): TrainingPlanView {
        val completions = completeWorkoutService.completions(plan.workouts.map { it.id })
        val blockNames = plan.blocks.associate { it.number to it.name }
        val lastWeek = plan.weeks.size
        return TrainingPlanView(
            id = plan.id,
            start = plan.start,
            end = plan.end(),
            blocks = plan.blocks,
            footnote = plan.footnote,
            closingMessage = plan.closingMessage,
            weeks = plan.weeks.map { week ->
                val days = (0..6).map { day ->
                    DayView(day, plan.dateOf(week.number, day), plan.workoutOn(week.number, day)?.let { view(it, plan, completions[it.id]) })
                }
                val workouts = days.mapNotNull { it.workout }
                WeekView(
                    number = week.number,
                    block = week.block,
                    blockName = blockNames[week.block],
                    volume = week.volume,
                    deload = week.deload,
                    race = week.race,
                    label = week.label,
                    phase = week.phase,
                    role = week.role,
                    monday = plan.dateOf(week.number, 0),
                    sunday = plan.dateOf(week.number, 6),
                    runningTime = workouts.filter { it.type != WorkoutType.MORNING_RUN }.sumOf { it.totalTime ?: 0 },
                    morningRuns = workouts.count { it.type == WorkoutType.MORNING_RUN },
                    completed = workouts.count { it.completed },
                    workouts = workouts.size,
                    previousWeek = (week.number - 1).takeIf { it >= 1 },
                    nextWeek = (week.number + 1).takeIf { it <= lastWeek },
                    days = days,
                )
            },
            today = today(plan, date),
            qualityReport = plan.qualityReport,
        )
    }

    private fun view(workout: Workout, plan: TrainingPlan, completion: WorkoutCompletion?) = WorkoutView(
        id = workout.id,
        week = workout.week,
        day = workout.day,
        date = plan.dateOf(workout.week, workout.day),
        type = workout.type,
        title = workout.title,
        level = workout.level,
        purpose = workout.purpose,
        summary = workout.summary,
        totalTime = workout.totalTime,
        targetTime = workout.targetTime,
        distance = workout.distance,
        pace = workout.pace,
        hr = workout.hr,
        controlRules = workout.controlRules,
        splits = workout.splits,
        garminNote = workout.garminNote,
        garminSteps = workout.garminSteps(),
        steps = workout.steps.map(::view),
        completed = completion?.completed ?: false,
        completedActivity = completion?.completedActivity,
        garminActivity = completion?.garminActivity,
    )

    private fun view(step: Step): StepView = StepView(
        number = step.number,
        kind = step.kind,
        duration = step.duration,
        repeat = step.repeat,
        zone = step.zone,
        garminTarget = step.garminTarget,
        pace = step.pace,
        garminPace = step.pace?.takeIf { step.garminTarget == GarminTarget.PACE }?.let(GarminPace::interval),
        hr = step.hr,
        note = step.note,
        steps = step.steps?.map(::view),
    )

    companion object {
        /**
         * Filteret Today (VIEW-01): med en workout i dag, også en morning run, vises den. På en hviledag og før
         * start vises næste workout, der ikke er en morning run. Er der kun morning runs tilbage, eller er
         * datoen efter sidste dag, er training planen gennemført – også før dens sidste dag.
         */
        fun today(plan: TrainingPlan, date: LocalDate): TodayView {
            val index = ChronoUnit.DAYS.between(plan.start, date)
            val days = plan.weeks.size * 7L
            val currentWeek = (Math.floorDiv(index, 7L) + 1).coerceIn(1L, plan.weeks.size.toLong()).toInt()
            if (index in 0 until days) {
                val week = (index / 7).toInt() + 1
                val day = (index % 7).toInt()
                if (plan.workoutOn(week, day) != null) return TodayView(date, TodayFilter.WORKOUT, week, day, currentWeek)
            }
            val next = if (index < days) nextWorkoutNotMorningRun(plan, maxOf(0L, index + 1)) else null
            return when {
                next == null -> TodayView(date, TodayFilter.COMPLETED, null, null, currentWeek)
                index < 0 -> TodayView(date, TodayFilter.BEFORE_START, next.week, next.day, currentWeek)
                else -> TodayView(date, TodayFilter.REST, next.week, next.day, currentWeek)
            }
        }

        private fun nextWorkoutNotMorningRun(plan: TrainingPlan, from: Long): Workout? =
            (from until plan.weeks.size * 7L).firstNotNullOfOrNull { i ->
                plan.workoutOn((i / 7).toInt() + 1, (i % 7).toInt())?.takeIf { it.type != WorkoutType.MORNING_RUN }
            }
    }
}

/**
 * Garmin-intervallet for en pace, der er mål (Feature-004, VIEW-01): en enkelt pace ±5″ (4:30 giver
 * 4:25–4:35), et interval −2″ i starten og +2″ i slutningen (4:40–4:45 giver 4:38–4:47). Er pacen tekst,
 * er der intet interval.
 */
object GarminPace {
    private val PACE = Regex("""^(\d+):(\d\d)(?:–(\d+):(\d\d))?$""")

    fun interval(pace: String): String? {
        val match = PACE.matchEntire(pace) ?: return null
        val (fromMinutes, fromSeconds, toMinutes, toSeconds) = match.destructured
        val from = fromMinutes.toInt() * 60 + fromSeconds.toInt()
        if (toMinutes.isEmpty()) return format(from - 5) + "–" + format(from + 5)
        val to = toMinutes.toInt() * 60 + toSeconds.toInt()
        return format(from - 2) + "–" + format(to + 2)
    }

    private fun format(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
