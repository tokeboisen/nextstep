package dk.nextstep.runningcoach.trainingplan.viewathletestatistics

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletions
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletion
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import org.springframework.stereotype.Service

// Bounded context Training Plan, use case "View athlete statistics": ProducktOwner/contexts/training-plan/features/Feature-011-view-athlete-statistics.md

/**
 * VIEW-01 "Statistics": plan compliance, the planned and the run km per week and the weekly training load, read from the
 * training plan (Feature-003 EVT-02) and the completed workouts (Feature-004 EVT-02, EVT-03, EVT-04 and EVT-05).
 * [currentWeek] is the week with [today]; null before the start and after the end of the training plan.
 */
data class StatisticsView(
    val today: LocalDate,
    val currentWeek: Int?,
    val compliance: PlanCompliance,
    val weeks: List<WeekStatistics>,
    val trainingLoad: TrainingLoad,
    /** Feature-016: without consent to health data only the planned km per week are shown; the rest is empty. */
    val healthDataPaused: Boolean = false,
)

/** Completed of planned; [percent] is rounded to a whole number, and null when nothing is planned yet. */
data class Ratio(val completed: Int, val planned: Int) {
    val percent: Int? get() = if (planned == 0) null else Math.round(completed * 100.0 / planned).toInt()
}

/**
 * Plan compliance up to and including today, without recovery runs. [runKm] is the run km of the completed workouts and
 * [plannedKm] the planned km of all the workouts; [withoutDistance] is the completed workouts counted with their planned
 * distance, because their Completed activity has no distance.
 */
data class PlanCompliance(
    val workouts: Ratio,
    val qualityWorkouts: Ratio,
    val runKm: BigDecimal,
    val plannedKm: BigDecimal,
    val withoutDistance: Int,
) {
    val distancePercent: Int? get() =
        if (plannedKm.signum() == 0) null else runKm.multiply(HUNDRED).divide(plannedKm, 0, RoundingMode.HALF_UP).toInt()

    private companion object {
        val HUNDRED = BigDecimal(100)
    }
}

/**
 * A week of the training plan: [plannedKm] is the week's volume. [runKm], [garminLoad] and [estimatedLoad] are null for
 * weeks after the current week. [testRace] is true when the week has a test race; [race] marks the race week.
 */
data class WeekStatistics(
    val number: Int,
    val monday: LocalDate,
    val deload: Boolean,
    val race: Boolean,
    val testRace: Boolean,
    val plannedKm: BigDecimal?,
    val runKm: BigDecimal?,
    val garminLoad: Int?,
    val estimatedLoad: Int?,
)

/**
 * The training load of the last 7 days and the average per 7 days of the last 28 days. [warning] is the early sign of
 * overload: more than [LIMIT] times the average, once the training plan has run for at least 28 days.
 */
data class TrainingLoad(
    val last7Days: Int,
    val average28Days: Int,
    val warning: Boolean,
    /** Completed workouts whose load is estimated, because there is no Training load from Garmin. */
    val estimatedWorkouts: Int,
) {
    companion object {
        val LIMIT = BigDecimal("1.3")
    }
}

@Service
@Profile(Apps.ATHLETE)
class AthleteStatisticsViews(
    private val trainingPlans: TrainingPlans,
    private val workoutCompletions: WorkoutCompletions,
    private val consents: dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents,
) {

    /** [athlete]'s statistics on [today]; null when the athlete has no training plan. */
    fun current(athlete: Athlete, today: LocalDate): StatisticsView? =
        trainingPlans.ofAthlete(athlete)?.trainingPlan?.let { plan ->
            if (!consents.consented(athlete)) {
                AthleteStatistics.of(plan, emptyMap(), today).let { view ->
                    view.copy(weeks = view.weeks.map { it.copy(runKm = null, garminLoad = null, estimatedLoad = null) }, healthDataPaused = true)
                }
            } else {
                AthleteStatistics.of(plan, workoutCompletions.completions(plan.workouts.map { it.id }), today)
            }
        }
}

object AthleteStatistics {

    /** The quality workouts in plan compliance. */
    private val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO, WorkoutType.LONG_RUN)

    /** The intensity factor of each workout type, for an estimated training load (minutes × factor). */
    private val FACTOR = mapOf(
        WorkoutType.RECOVERY to BigDecimal("1.0"),
        WorkoutType.EASY to BigDecimal("1.5"),
        WorkoutType.LONG_RUN to BigDecimal("1.5"),
        WorkoutType.TEMPO to BigDecimal("2.5"),
        WorkoutType.THRESHOLD to BigDecimal("3.0"),
        WorkoutType.SPEED to BigDecimal("3.0"),
        WorkoutType.TEST_RACE to BigDecimal("3.5"),
        WorkoutType.RACE to BigDecimal("3.5"),
    )

    private const val LOAD_DAYS = 28L

    fun of(plan: TrainingPlan, completions: Map<String, WorkoutCompletion>, today: LocalDate): StatisticsView {
        fun date(w: Workout) = plan.dateOf(w.week, w.day)
        fun completed(w: Workout) = completions[w.id]?.completed == true

        // Plan compliance: the workouts up to and including today, without recovery runs.
        val untilToday = plan.workouts.filter { it.type != WorkoutType.RECOVERY && date(it) <= today }
        val done = untilToday.filter(::completed)
        val compliance = PlanCompliance(
            workouts = Ratio(done.size, untilToday.size),
            qualityWorkouts = Ratio(done.count { it.type in QUALITY }, untilToday.count { it.type in QUALITY }),
            runKm = done.sumOf { runKm(it, completions[it.id]) },
            plannedKm = untilToday.sumOf { it.distance ?: BigDecimal.ZERO },
            withoutDistance = done.count { actualKm(completions[it.id]) == null },
        )

        val index = plan.dayIndex(today)
        val currentWeek = if (index < 0 || today > plan.end()) null else (index / 7 + 1).toInt()
        val loads = plan.workouts.filter(::completed).associateWith { load(it, completions[it.id]) }
        val lastWeek = currentWeek ?: if (index < 0) 0 else plan.weeks.size
        val weeks = plan.weeks.map { week ->
            val inWeek = plan.workouts.filter { it.week == week.number }
            val shown = week.number <= lastWeek
            val weekLoads = loads.filterKeys { it.week == week.number }.values
            WeekStatistics(
                number = week.number,
                monday = plan.dateOf(week.number, 0),
                deload = week.deload,
                race = week.race,
                testRace = inWeek.any { it.type == WorkoutType.TEST_RACE },
                plannedKm = week.volume,
                runKm = if (shown) inWeek.filter { it.type != WorkoutType.RECOVERY && completed(it) }.sumOf { runKm(it, completions[it.id]) } else null,
                garminLoad = if (shown) weekLoads.filterNot { it.estimated }.sumOf { it.value } else null,
                estimatedLoad = if (shown) weekLoads.filter { it.estimated }.sumOf { it.value } else null,
            )
        }

        fun loadBetween(days: Long) = loads.filterKeys { date(it) in today.minusDays(days - 1)..today }.values.sumOf { it.value }
        val last7 = loadBetween(7)
        val average = BigDecimal(loadBetween(LOAD_DAYS)).divide(BigDecimal(4), 0, RoundingMode.HALF_UP)
        val longEnough = index >= LOAD_DAYS - 1
        val trainingLoad = TrainingLoad(
            last7Days = last7,
            average28Days = average.toInt(),
            warning = longEnough && average.signum() > 0 && BigDecimal(last7) > average.multiply(TrainingLoad.LIMIT),
            estimatedWorkouts = loads.values.count { it.estimated },
        )
        return StatisticsView(today, currentWeek, compliance, weeks, trainingLoad)
    }

    /** The distance of the Completed activity (from Garmin or entered by the athlete), or null when it has none. */
    private fun actualKm(completion: WorkoutCompletion?): BigDecimal? =
        completion?.garminActivity?.distance ?: completion?.completedActivity?.distance

    /** The run km of a completed workout: the Completed activity's distance, otherwise the planned distance. */
    private fun runKm(workout: Workout, completion: WorkoutCompletion?): BigDecimal =
        actualKm(completion) ?: workout.distance ?: BigDecimal.ZERO

    private data class Load(val value: Int, val estimated: Boolean)

    /**
     * The Training load from Garmin; otherwise the duration in minutes × the workout type's factor. The duration is the
     * Garmin activity's or the entered Duration, otherwise the planned total time (or the target time of a race).
     */
    private fun load(workout: Workout, completion: WorkoutCompletion?): Load {
        completion?.garminActivity?.trainingLoad?.let { return Load(it.setScale(0, RoundingMode.HALF_UP).toInt(), estimated = false) }
        val seconds = completion?.garminActivity?.duration
            ?: completion?.completedActivity?.duration
            ?: workout.totalTime?.let { it * 60L }
            ?: workout.targetTime?.let(::seconds)
            ?: 0L
        val factor = FACTOR.getValue(workout.type)
        return Load(BigDecimal(seconds).divide(BigDecimal(60), 4, RoundingMode.HALF_UP).multiply(factor).setScale(0, RoundingMode.HALF_UP).toInt(), estimated = true)
    }

    /** "~21:15" or "1:35:00" in seconds; null when it cannot be read. */
    private fun seconds(time: String): Long? =
        time.trim().removePrefix("~").split(":").map { it.trim().toLongOrNull() ?: return null }
            .takeIf { it.size in 2..3 }?.fold(0L) { total, part -> total * 60 + part }
}
