package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedSteps
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Block
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.ClosingMessage
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepTarget
import dk.nextstep.runningcoach.trainingplan.coachfeedback.CoachFeedbackWritten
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
import dk.nextstep.runningcoach.usermanagement.Athlete
import org.springframework.stereotype.Service

/**
 * What VIEW-01/VIEW-03 "Training plan" shows: the training plan with weeks, days and workouts, each workout's
 * recorded completion (and Completed activity for VIEW-05/VIEW-06) and the filter Today for a given date.
 * The texts are made in the web app; here are only the data and the calculations Feature-004 describes.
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
    /** The quality report from Feature-003 (Plan-rules.md, R-110); null before the engine has calculated the plan. */
    val qualityReport: QualityReport? = null,
    /**
     * Feature-016: without consent to health data the plan is shown without HR targets, and the Completed activities and
     * the coach feedback are hidden.
     */
    val healthDataPaused: Boolean = false,
)

/**
 * A week in the filter Week. [runningTime] (minutes) adds up the total time of the week's workouts without
 * recovery runs and without workouts without a total time. [completed]/[workouts] count all the week's workouts, also
 * recovery runs. [previousWeek] and [nextWeek] are null in the first and last week, where ‹ and › are disabled.
 */
data class WeekView(
    val number: Int,
    val block: Int,
    val blockName: String?,
    val volume: BigDecimal?,
    val deload: Boolean,
    val race: Boolean,
    val label: String?,
    /** Phase and role (Plan-rules.md). */
    val phase: Phase?,
    val role: WeekRole?,
    val monday: LocalDate,
    val sunday: LocalDate,
    val runningTime: Int,
    val recoveryRuns: Int,
    val completed: Int,
    val workouts: Int,
    val previousWeek: Int?,
    val nextWeek: Int?,
    val days: List<DayView>,
)

/** A day of the week, Monday (0) to Sunday (6). A day without a workout is shown as "Rest". */
data class DayView(val day: Int, val date: LocalDate, val workout: WorkoutView?)

/**
 * AGG-02 Workout with its recorded completion (AGG-01's field Completed) and its Completed activity, if any:
 * [completedActivity] is AGG-04, which the athlete has entered (VIEW-06), and [garminActivity] is AGG-03 from Garmin
 * Connect (VIEW-04).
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
    val structureNote: String?,
    val activitySteps: Int,
    val steps: List<StepView>,
    val completed: Boolean,
    val completedActivity: CompletedActivity?,
    val garminActivity: GarminCompletedActivity?,
    /** Feature-012 VIEW-02 "Coach feedback": the latest feedback with its feedback model; null without feedback. */
    val coachFeedback: CoachFeedbackWritten?,
    /** AGG-05 from an activity file (VIEW-04), and each period checked against its planned step. */
    val fileActivity: FileCompletedActivity? = null,
    val periodChecks: List<PeriodCheck> = emptyList(),
)

/**
 * A period of AGG-05 against its planned activity step (VIEW-04): [step] is the step's label, e.g. "Run 3", and
 * [paceOnTarget] and [hrOnTarget] say whether the period's average was within the step's pace range (as the step shows
 * it, Feature-004) and HR; null when the step has no such target or the period has no value.
 */
data class PeriodCheck(val period: String, val step: String?, val paceOnTarget: Boolean?, val hrOnTarget: Boolean?)

/** An activity step. [paceRange] is the pace range when pace is the target and is a number or a range. */
data class StepView(
    val number: Int?,
    val kind: StepKind?,
    val duration: String?,
    val repeat: Int?,
    val zone: String?,
    val target: StepTarget?,
    val pace: String?,
    val paceRange: String?,
    val hr: String?,
    val note: String?,
    val steps: List<StepView>?,
)

/** What the filter Today shows on a date (VIEW-01). */
enum class TodayFilter {
    /** The day has a workout, also if it is only a recovery run: it is shown with the kicker "Today". */
    WORKOUT,

    /** Rest day: "<day date>: rest" and the next workout that is not a recovery run ("Next workout"). */
    REST,

    /** Before the training plan starts: "<day date>: before start" and the first workout ("Next workout"). */
    BEFORE_START,

    /** No workout other than recovery runs is left: "Training plan completed" and Closing message. */
    COMPLETED,
}

/**
 * The filter Today for [date]. [week]/[day] is the workout that is shown (today's or the next); null when
 * the training plan is completed. [currentWeek] is the week with the date, limited to the first and last week.
 */
data class TodayView(val date: LocalDate, val filter: TodayFilter, val week: Int?, val day: Int?, val currentWeek: Int)

@Service
@Profile(Apps.ATHLETE)
class TrainingPlanViews(
    private val trainingPlans: TrainingPlans,
    private val workoutCompletions: WorkoutCompletions,
    private val consents: HealthDataConsents,
) {

    /** [athlete]'s training plan as SVC-01 "Training plan engine" last calculated it; null before it exists. */
    fun current(athlete: Athlete, date: LocalDate): TrainingPlanView? =
        trainingPlans.ofAthlete(athlete)?.let { view(it.trainingPlan, date, paused = !consents.consented(athlete)) }

    fun find(trainingPlan: String, date: LocalDate): TrainingPlanView? = trainingPlans.latest(trainingPlan)?.let { stored ->
        view(stored.trainingPlan, date, paused = stored.athlete?.let { !consents.consent(it).consent } ?: false)
    }

    private fun view(plan: TrainingPlan, date: LocalDate, paused: Boolean): TrainingPlanView {
        val completions = workoutCompletions.completions(plan.workouts.map { it.id })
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
                    DayView(day, plan.dateOf(week.number, day), plan.workoutOn(week.number, day)?.let { view(it, plan, completions[it.id], paused) })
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
                    runningTime = workouts.filter { it.type != WorkoutType.RECOVERY }.sumOf { it.totalTime ?: 0 },
                    recoveryRuns = workouts.count { it.type == WorkoutType.RECOVERY },
                    completed = workouts.count { it.completed },
                    workouts = workouts.size,
                    previousWeek = (week.number - 1).takeIf { it >= 1 },
                    nextWeek = (week.number + 1).takeIf { it <= lastWeek },
                    days = days,
                )
            },
            today = today(plan, date),
            qualityReport = plan.qualityReport,
            healthDataPaused = paused,
        )
    }

    private fun view(workout: Workout, plan: TrainingPlan, completion: WorkoutCompletion?, paused: Boolean) = WorkoutView(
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
        hr = if (paused) "" else workout.hr,
        controlRules = workout.controlRules,
        splits = workout.splits,
        structureNote = workout.structureNote,
        activitySteps = workout.activitySteps(),
        steps = workout.steps.map { view(it, paused) },
        completed = completion?.completed ?: false,
        completedActivity = completion?.completedActivity?.takeUnless { paused },
        garminActivity = completion?.garminActivity?.takeUnless { paused },
        coachFeedback = completion?.coachFeedback?.takeIf { completion.completed && !paused },
        fileActivity = completion?.fileActivity?.takeUnless { paused },
        periodChecks = completion?.fileActivity?.takeUnless { paused }?.let { periodChecks(workout, it) }.orEmpty(),
    )

    private fun periodChecks(workout: Workout, file: FileCompletedActivity): List<PeriodCheck> {
        val steps = PlannedSteps.flatten(workout).associateBy { it.ref }
        val shown = workout.steps.flatMap { top -> top.steps?.let { inner -> List(top.repeat ?: 1) { inner }.flatten() } ?: listOf(top) }
        return file.periods.mapIndexed { i, p ->
            val step = p.plannedStep?.let(steps::get)
            val source = step?.let { s -> shown.getOrNull(PlannedSteps.flatten(workout).indexOfFirst { it.ref == s.ref }) }
            val range = source?.takeIf { it.target == StepTarget.PACE }?.pace?.let(PaceRange::interval)?.let(PlannedSteps::pace)
            PeriodCheck(
                period = "P${i + 1}",
                step = step?.let { s -> (KIND_LABEL[s.kind] ?: s.kind.name) + (s.repetition?.let { " $it" } ?: "") },
                paceOnTarget = if (range != null && p.averagePace != null) p.averagePace in range else null,
                hrOnTarget = if (step != null && p.averageHr != null && (step.hrLow != null || step.hrHigh != null)) {
                    (step.hrLow == null || p.averageHr >= step.hrLow) && (step.hrHigh == null || p.averageHr <= step.hrHigh)
                } else {
                    null
                },
            )
        }
    }

    private fun view(step: Step, paused: Boolean): StepView = StepView(
        number = step.number,
        kind = step.kind,
        duration = step.duration,
        repeat = step.repeat,
        zone = step.zone,
        target = step.target,
        pace = step.pace,
        paceRange = step.pace?.takeIf { step.target == StepTarget.PACE }?.let(PaceRange::interval),
        hr = step.hr.takeUnless { paused },
        note = step.note,
        steps = step.steps?.map { view(it, paused) },
    )

    companion object {
        private val KIND_LABEL = mapOf(StepKind.WARM_UP to "Warm-up", StepKind.RUN to "Run", StepKind.RECOVERY to "Recovery", StepKind.REST to "Rest", StepKind.COOL_DOWN to "Cool-down")

        /**
         * The filter Today (VIEW-01): with a workout today, also a recovery run, it is shown. On a rest day and before
         * the start, the next workout that is not a recovery run is shown. If only recovery runs are left, or the
         * date is after the last day, the training plan is completed – also before its last day.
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
            val next = if (index < days) nextWorkoutNotRecoveryRun(plan, maxOf(0L, index + 1)) else null
            return when {
                next == null -> TodayView(date, TodayFilter.COMPLETED, null, null, currentWeek)
                index < 0 -> TodayView(date, TodayFilter.BEFORE_START, next.week, next.day, currentWeek)
                else -> TodayView(date, TodayFilter.REST, next.week, next.day, currentWeek)
            }
        }

        private fun nextWorkoutNotRecoveryRun(plan: TrainingPlan, from: Long): Workout? =
            (from until plan.weeks.size * 7L).firstNotNullOfOrNull { i ->
                plan.workoutOn((i / 7).toInt() + 1, (i % 7).toInt())?.takeIf { it.type != WorkoutType.RECOVERY }
            }
    }
}

/**
 * The pace range for a pace that is the target (Feature-004, VIEW-01): a single pace ±5″ (4:30 gives
 * 4:25–4:35), a range −2″ at the start and +2″ at the end (4:40–4:45 gives 4:38–4:47). If the pace is text,
 * there is no interval.
 */
object PaceRange {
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
