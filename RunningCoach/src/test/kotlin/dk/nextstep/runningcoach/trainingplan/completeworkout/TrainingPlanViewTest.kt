package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans.workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.GarminTarget
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get

/**
 * Feature-004, VIEW-01/VIEW-03 "Training plan": the scenarios for the filters Today and Week, tested on the API
 * the web app shows. The tests read a training plan the engine has built (TestTrainingPlans.built: start Monday
 * 2 November 2026, 12 weeks towards 5 km), or record their own small training plans. The plans do not belong to an
 * athlete, so Feature-003 SVC-01 does not recalculate them.
 *
 * The scenario "Plan shows the week the athlete looked at last" is UI state on the device (localStorage) and has
 * no server test; the web app uses [TodayView.currentWeek] when no week is remembered.
 */
class TrainingPlanViewTest : IntegrationTest() {

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var views: TrainingPlanViews


    /** A training plan the engine has built (TestTrainingPlans.built), under a new ID. */
    private val builtPlan: String by lazy { record(TestTrainingPlans.built(TestTrainingPlans.uniqueId("plan"))).id }

    // Scenario: Today on a rest day
    @Test
    fun `Today on a rest day - VIEW-01 shows the next workout that is not a morning run`() {
        val plan = record(
            TestTrainingPlans.plan(
                TestTrainingPlans.uniqueId("rest"),
                LocalDate.of(2026, 11, 2),
                weeks = 1,
                workouts = listOf(workout(1, 1, WorkoutType.MORNING_RUN), workout(1, 2, WorkoutType.EASY)),
            ),
        )

        view(plan.id, LocalDate.of(2026, 11, 2)).andExpect {
            status { isOk() }
            jsonPath("$.today.date") { value("2026-11-02") }
            jsonPath("$.today.filter") { value("REST") }
            jsonPath("$.today.week") { value(1) }
            jsonPath("$.today.day") { value(2) }
        }
        // The built plan: Monday of the deload week (week 4) is a rest day, and the next workout is Tuesday's speed workout.
        view(builtPlan, LocalDate.of(2026, 11, 23)).andExpect {
            jsonPath("$.today.filter") { value("REST") }
            jsonPath("$.today.week") { value(4) }
            jsonPath("$.today.day") { value(1) }
            jsonPath("$.weeks[3].days[1].workout.type") { value("SPEED") }
        }
    }

    // Scenario: Today before the training plan starts
    @Test
    fun `Today before the training plan starts - VIEW-01 shows the first workout that is not a morning run`() {
        view(builtPlan, LocalDate.of(2026, 10, 31)).andExpect {
            status { isOk() }
            jsonPath("$.today.filter") { value("BEFORE_START") }
            jsonPath("$.start") { value("2026-11-02") }
            jsonPath("$.today.week") { value(1) }
            jsonPath("$.today.day") { value(1) }
        }
        val plan = record(
            TestTrainingPlans.plan(
                TestTrainingPlans.uniqueId("before-start"),
                LocalDate.of(2026, 11, 2),
                weeks = 1,
                workouts = listOf(workout(1, 0, WorkoutType.MORNING_RUN), workout(1, 3, WorkoutType.TEMPO)),
            ),
        )
        view(plan.id, LocalDate.of(2026, 10, 1)).andExpect {
            jsonPath("$.today.filter") { value("BEFORE_START") }
            jsonPath("$.today.week") { value(1) }
            jsonPath("$.today.day") { value(3) }
        }
    }

    // Scenario: Today after the last day of the training plan
    @Test
    fun `Today after the last day of the training plan - VIEW-01 shows Training plan completed with the closing message`() {
        view(builtPlan, LocalDate.of(2027, 1, 25)).andExpect {
            status { isOk() }
            jsonPath("$.end") { value("2027-01-24") }
            jsonPath("$.today.filter") { value("COMPLETED") }
            jsonPath("$.today.week") { value(null) }
            jsonPath("$.closingMessage.title") { value("Next step") }
        }
    }

    // Scenario: Today with only a morning run
    @Test
    fun `Today with only a morning run - VIEW-01 shows the morning run with the kicker Today`() {
        view(builtPlan, LocalDate.of(2026, 11, 9)).andExpect {
            status { isOk() }
            jsonPath("$.today.filter") { value("WORKOUT") }
            jsonPath("$.today.week") { value(2) }
            jsonPath("$.today.day") { value(0) }
            jsonPath("$.weeks[1].days[0].workout.type") { value("MORNING_RUN") }
        }
    }

    // Scenario: Only morning runs are left
    @Test
    fun `Only morning runs are left - VIEW-01 shows Training plan completed before the last day`() {
        val plan = record(
            TestTrainingPlans.plan(
                TestTrainingPlans.uniqueId("mornings-left"),
                LocalDate.of(2026, 11, 2),
                weeks = 2,
                workouts = listOf(
                    workout(1, 0, WorkoutType.EASY),
                    workout(1, 2, WorkoutType.MORNING_RUN),
                    workout(2, 0, WorkoutType.MORNING_RUN),
                ),
            ),
        )

        view(plan.id, LocalDate.of(2026, 11, 3)).andExpect {
            status { isOk() }
            jsonPath("$.today.filter") { value("COMPLETED") }
        }
    }

    // Scenario: A Garmin step with pace as target
    @Test
    fun `A Garmin step with pace as target - VIEW-01 shows the Garmin interval and marks pace as Garmin target`() {
        val plan = record(
            TestTrainingPlans.plan(
                TestTrainingPlans.uniqueId("garmin"),
                LocalDate.of(2026, 11, 2),
                weeks = 1,
                workouts = listOf(
                    workout(
                        1, 1, WorkoutType.TEMPO,
                        steps = listOf(
                            Step(1, StepKind.RUN, "20:00", garminTarget = GarminTarget.PACE, pace = "4:30", hr = "159–168"),
                            Step(2, StepKind.RUN, "10:00", garminTarget = GarminTarget.PACE, pace = "4:40–4:45", hr = "150–158"),
                            Step(3, StepKind.COOL_DOWN, "10:00", garminTarget = GarminTarget.HR, pace = "6:00", hr = "<135"),
                            Step(4, StepKind.REST, "2:00", garminTarget = GarminTarget.PACE, pace = "Walk/stand", hr = "<130"),
                        ),
                    ),
                ),
            ),
        )

        view(plan.id, LocalDate.of(2026, 11, 3)).andExpect {
            status { isOk() }
            jsonPath("$.weeks[0].days[1].workout.steps[0].pace") { value("4:30") }
            jsonPath("$.weeks[0].days[1].workout.steps[0].garminPace") { value("4:25–4:35") }
            jsonPath("$.weeks[0].days[1].workout.steps[0].garminTarget") { value("PACE") }
            jsonPath("$.weeks[0].days[1].workout.steps[0].hr") { value("159–168") }
            jsonPath("$.weeks[0].days[1].workout.steps[1].garminPace") { value("4:38–4:47") }
            // HR is the target: the pace is a check and gets no Garmin interval.
            jsonPath("$.weeks[0].days[1].workout.steps[2].garminTarget") { value("HR") }
            jsonPath("$.weeks[0].days[1].workout.steps[2].garminPace") { value(null) }
            // A pace in text has no interval.
            jsonPath("$.weeks[0].days[1].workout.steps[3].garminPace") { value(null) }
        }
    }

    // Rule (VIEW-01): the number of Garmin steps counts each step in a repeat once.
    @Test
    fun `The number of Garmin steps counts each step inside a repeat once - VIEW-01`() {
        view(builtPlan, LocalDate.of(2026, 11, 3)).andExpect {
            // 2 × 10-20-30: warm-up, block 1 (3 steps in the repeat), walk, block 2 (3 steps) and cool-down = 9 Garmin steps.
            jsonPath("$.weeks[0].days[1].workout.garminSteps") { value(9) }
            jsonPath("$.weeks[0].days[1].workout.steps[1].repeat") { value(5) }
            jsonPath("$.weeks[0].days[1].workout.steps[1].steps.length()") { value(3) }
        }
    }

    // Scenario: The first time, Plan shows the current week
    @Test
    fun `The first time, Plan shows the current week - VIEW-01 currentWeek is the week with today's date`() {
        view(builtPlan, LocalDate.of(2026, 11, 18)).andExpect { jsonPath("$.today.currentWeek") { value(3) } }
        // Limited to the training plan's first and last week.
        view(builtPlan, LocalDate.of(2026, 10, 1)).andExpect { jsonPath("$.today.currentWeek") { value(1) } }
        view(builtPlan, LocalDate.of(2027, 3, 1)).andExpect { jsonPath("$.today.currentWeek") { value(12) } }
    }

    // Scenario: The athlete moves to the next week
    @Test
    fun `The athlete moves to the next week - the next week after week 4 is week 5`() {
        view(builtPlan, LocalDate.of(2026, 11, 2)).andExpect {
            jsonPath("$.weeks[3].number") { value(4) }
            jsonPath("$.weeks[3].previousWeek") { value(3) }
            jsonPath("$.weeks[3].nextWeek") { value(5) }
            jsonPath("$.weeks[4].number") { value(5) }
        }
    }

    // Scenario: There is no week after the last week
    @Test
    fun `There is no week after the last week - the button › is disabled in week 12`() {
        view(builtPlan, LocalDate.of(2026, 11, 2)).andExpect {
            jsonPath("$.weeks.length()") { value(12) }
            jsonPath("$.weeks[11].nextWeek") { value(null) }
            jsonPath("$.weeks[11].previousWeek") { value(11) }
            jsonPath("$.weeks[0].previousWeek") { value(null) }
        }
    }

    // Scenario: A race week
    @Test
    fun `A race week - Week 12 is a race week, and the running time does not include the 5 km test`() {
        view(builtPlan, LocalDate.of(2026, 11, 2)).andExpect {
            jsonPath("$.weeks[11].race") { value(true) }
            jsonPath("$.weeks[11].deload") { value(false) }
            jsonPath("$.weeks[11].days[5].workout.type") { value("RACE") }
            jsonPath("$.weeks[11].days[5].workout.totalTime") { value(null) }
            jsonPath("$.weeks[11].days[5].workout.targetTime") { value("~21:04") }
            // Easy 57 + Threshold 38; morning runs and the 5 km test do not count.
            jsonPath("$.weeks[11].runningTime") { value(95) }
        }
    }

    // Scenario: A deload week
    @Test
    fun `A deload week - Week 4 has seven day cards, and the days without a workout are Rest`() {
        view(builtPlan, LocalDate.of(2026, 11, 2)).andExpect {
            jsonPath("$.weeks[3].deload") { value(true) }
            jsonPath("$.weeks[3].race") { value(false) }
            jsonPath("$.weeks[3].days.length()") { value(7) }
            jsonPath("$.weeks[3].days[0].workout") { value(null) }
            jsonPath("$.weeks[3].days[4].workout") { value(null) }
            jsonPath("$.weeks[3].days[1].workout.type") { value("SPEED") }
        }
    }

    // Rule (VIEW-01, VIEW-03): the week's key figures.
    @Test
    fun `The week figures - volume, running time without morning runs, morning runs and completed x of y`() {
        view(builtPlan, LocalDate.of(2026, 11, 2)).andExpect {
            jsonPath("$.weeks[1].block") { value(1) }
            jsonPath("$.weeks[1].blockName") { value("General phase") }
            jsonPath("$.weeks[1].role") { value("LOAD_2") }
            jsonPath("$.weeks[1].volume") { value(33) }
            jsonPath("$.weeks[1].monday") { value("2026-11-09") }
            jsonPath("$.weeks[1].sunday") { value("2026-11-15") }
            // Speed 37 + Easy 31 + Tempo 40 + Long run 57 + Easy 25.
            jsonPath("$.weeks[1].runningTime") { value(190) }
            jsonPath("$.weeks[1].morningRuns") { value(2) }
            jsonPath("$.weeks[1].completed") { value(0) }
            jsonPath("$.weeks[1].workouts") { value(7) }
            jsonPath("$.weeks[1].days[2].date") { value("2026-11-11") }
        }
    }

    // Feature-003: the athlete's training plan is the one SVC-01 recorded last for the athlete; plans without an athlete are not shown.
    @Test
    fun `The athlete's training plan is the one recorded last for the athlete - Feature-003 EVT-02`() {
        val athlete = Athlete("view-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))
        assertNull(views.current(athlete, LocalDate.of(2026, 11, 3)))
        val first = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("first"), LocalDate.of(2026, 11, 2), weeks = 1, workouts = listOf(workout(1, 1)))
        trainingPlans.record(first, athlete)
        record(TestTrainingPlans.plan(TestTrainingPlans.uniqueId("other"), LocalDate.of(2026, 11, 2), weeks = 1, workouts = listOf(workout(1, 1))))
        val second = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("second"), LocalDate.of(2026, 11, 2), weeks = 1, workouts = listOf(workout(1, 1)))
        trainingPlans.record(second, athlete)

        val view = checkNotNull(views.current(athlete, LocalDate.of(2026, 11, 3)))
        assertEquals(second.id, view.id)
        assertEquals(TodayFilter.WORKOUT, view.today.filter)
    }

    @Test
    fun `An unknown training plan is not found`() {
        mockMvc.get("/api/training-plans/${TestTrainingPlans.uniqueId("unknown")}") { with(athlete()) }
            .andExpect { status { isNotFound() } }
    }

    private fun record(plan: TrainingPlan): TrainingPlan = plan.also { trainingPlans.record(it) }

    private fun view(trainingPlan: String, date: LocalDate) =
        mockMvc.get("/api/training-plans/$trainingPlan?date=$date") { with(athlete()) }
}
