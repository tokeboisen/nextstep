package dk.nextstep.runningcoach.trainingplan

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Block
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

/** Små training plans til testene. Hver workout får sit eget ID, og hver training plan et unikt ID. */
object TestTrainingPlans {

    fun uniqueId(name: String) = "$name-${UUID.randomUUID().toString().take(8)}"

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
        title = "$type uge $week dag $day",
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
        weeks = (1..weeks).map { Week(number = it, block = 1, volume = BigDecimal(20)) },
        closingMessage = ClosingMessage("Next step", "Plan the next block."),
        workouts = workouts,
    )
}
