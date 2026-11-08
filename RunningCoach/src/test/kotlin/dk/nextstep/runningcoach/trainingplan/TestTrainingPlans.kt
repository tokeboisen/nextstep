package dk.nextstep.runningcoach.trainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Block
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.BuildTrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Phase
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlanGoal
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WeekRole
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.ZoneValues
import java.time.DayOfWeek
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.ClosingMessage
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.GarminTarget
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Week
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Small training plans for the tests. Each workout gets its own ID, and each training plan a unique ID. */
object TestTrainingPlans {

    fun uniqueId(name: String) = "$name-${UUID.randomUUID().toString().take(8)}"

    /** The tests' zones: LT HR 169, LT pace 4:29/km and max HR 189. */
    val ZONES: ZoneValues = ZoneValues.of(169, 269, 189)

    /**
     * The tests' week (Feature-002 CMD-03): Monday and Friday recovery, Tuesday speed, Wednesday and Sunday easy, Thursday
     * threshold/tempo and Saturday long run.
     */
    val WEEK: List<AvailableDay> = listOf(
        AvailableDay(DayOfWeek.MONDAY, TrainingFocus.RECOVERY, false),
        AvailableDay(DayOfWeek.TUESDAY, TrainingFocus.SPEED, false),
        AvailableDay(DayOfWeek.WEDNESDAY, TrainingFocus.EASY_RUN, false),
        AvailableDay(DayOfWeek.THURSDAY, TrainingFocus.THRESHOLD_TEMPO, false),
        AvailableDay(DayOfWeek.FRIDAY, TrainingFocus.RECOVERY, false),
        AvailableDay(DayOfWeek.SATURDAY, TrainingFocus.LONG_RUN, false),
        AvailableDay(DayOfWeek.SUNDAY, TrainingFocus.EASY_RUN, false),
    )

    /** Monday 2 November 2026: the start of the test plans. */
    val START: LocalDate = LocalDate.of(2026, 11, 2)

    /** Saturday 23 January 2027: the test plans' goal race (5 km), in week 12. */
    val GOAL_DATE: LocalDate = LocalDate.of(2027, 1, 23)

    /**
     * A training plan as the engine builds it from Plan-rules.md (Feature-003): from [START] towards 5 km on [GOAL_DATE]
     * with [WEEK], 31 km per week and [ZONES].
     */
    fun built(id: String, weeklyKm: Int = 31): TrainingPlan =
        BuildTrainingPlan(id, START, PlanGoal(GoalDistance.FIVE_KM, 5.0, GOAL_DATE), emptyList(), WEEK, weeklyKm, ZONES).build()

    fun workout(
        week: Int,
        day: Int,
        type: WorkoutType = WorkoutType.EASY,
        totalTime: Int? = 30,
        steps: List<Step> = listOf(
            Step(number = 1, kind = StepKind.RUN, duration = "30:00", garminTarget = GarminTarget.HR, pace = "5:45–6:00", hr = "<140"),
        ),
    ) = Workout(
        id = UUID.randomUUID().toString(),
        week = week,
        day = day,
        type = type,
        title = "$type week $week day $day",
        purpose = "Test",
        summary = "Test",
        totalTime = totalTime,
        pace = "5:45–6:00",
        hr = "<140",
        steps = steps,
    )

    fun plan(id: String, start: LocalDate, weeks: Int, workouts: List<Workout>) = TrainingPlan(
        id = id,
        start = start,
        blocks = listOf(Block(1, "Test")),
        weeks = (1..weeks).map { Week(number = it, block = 1, volume = BigDecimal(20), phase = Phase.GENERAL, role = WeekRole.LOAD_1) },
        closingMessage = ClosingMessage("Next step", "Plan the next block."),
        workouts = workouts,
    )
}
