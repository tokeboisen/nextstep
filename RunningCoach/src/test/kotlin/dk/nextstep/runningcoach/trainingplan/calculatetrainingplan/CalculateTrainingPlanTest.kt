package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.athleteprofile.managegoals.PlanTestRaces
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalRemoved
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetDefaultGoal
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetPlanStart
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetPrimaryGoal
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRaceInput
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistanceCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDayInput
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetAvailableDays
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetCurrentWeeklyDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.TrainingPlanViews
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user

/**
 * Feature-003 "Calculate training plan": SVC-01 "Training plan engine" → CMD-02 "Plan blocks and weeks" and CMD-01
 * "Calculate workouts" → EVT-02 "Training plan updated", the scenarios in sections 7 and 9 and the rules in section 7.
 *
 * The engine always builds the training plan from TrainingParadigme/Plan-rules.md (resolved question 11, version 32); the
 * rules are tested without a database in PlanRulesTest. Each test has its own athlete with LT HR 169, LT pace 4:29/km, max
 * HR 189, 31 km per week and the test week (TestTrainingPlans.WEEK) and gives SVC-01 today's date, so the dates are the same
 * as in the scenarios. Stimuli come from Feature-002's and Feature-006's own commands.
 */
class CalculateTrainingPlanTest : IntegrationTest() {

    @Autowired
    private lateinit var engine: TrainingPlanEngine

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var goals: Goals

    @Autowired
    private lateinit var goalsService: ManageGoalsService

    @Autowired
    private lateinit var setDefaultGoal: SetDefaultGoal

    @Autowired
    private lateinit var profileService: ManageRunningProfileService

    @Autowired
    private lateinit var completeWorkoutService: CompleteWorkoutService

    @Autowired
    private lateinit var views: TrainingPlanViews

    @Autowired
    private lateinit var profiles: AthleteRunningProfiles

    private val athlete = Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))

    @org.junit.jupiter.api.BeforeEach
    fun consentToHealthDataForTheTestAthlete() {
        consented(athlete)
    }

    // Automation, Scenario: The training plan is created when the first goal is set
    @Test
    fun `The training plan is created when the first goal is set - SVC-01 performs CMD-01, the plan runs from 2 November 2026 to 23 January 2027, and EVT-02 is recorded`() {
        profile()
        // Given there is no training plan
        assertNull(trainingPlans.ofAthlete(athlete))
        // When EVT-09 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027 and Plan start Monday 2 November 2026
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)

        assertTrue(engine.reactToStimuli(athlete, OCTOBER_28_2026))

        // Then the training plan runs from Monday 2 November 2026 to Saturday 23 January 2027, and EVT-02 is recorded
        val stored = checkNotNull(trainingPlans.ofAthlete(athlete))
        val plan = stored.trainingPlan
        assertEquals(1L, stored.version)
        assertEquals(NOVEMBER_2_2026, plan.start)
        assertEquals(JANUARY_23_2027, plan.workouts.maxOf { plan.dateOf(it.week, it.day) })
        assertEquals(12, plan.weeks.size)
        assertTrue(plan.weeks.all { it.role != null && it.phase != null })
        assertTrue(plan.workouts.all { it.definition != null })
        // The plan is checked against the paradigm and has a quality report (R-110).
        val report = checkNotNull(plan.qualityReport)
        assertEquals(emptyList(), report.failedRequirements())
        assertEquals((1..12).map { "K-%02d".format(it) } + (20..27).map { "K-$it" }, report.checks.map { it.id })
        // Without new stimuli no new EVT-02 is recorded.
        assertFalse(engine.reactToStimuli(athlete, OCTOBER_28_2026))
    }

    // Resolved question 11 (version 32): a training plan requires a primary goal, zones, available days and weekly distance.
    @Test
    fun `Without a goal, zones, available days and weekly distance there is no training plan - SVC-01`() {
        assertEquals(listOf("primary goal", "LT HR and LT pace", "available days", "weekly distance"), engine.missing(athlete))
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        setLt(ltPace = 269)

        assertFalse(engine.reactToStimuli(athlete, OCTOBER_28_2026))
        assertEquals(listOf("available days", "weekly distance"), engine.missing(athlete))
        assertNull(trainingPlans.ofAthlete(athlete))

        profile()
        assertTrue(engine.reactToStimuli(athlete, OCTOBER_28_2026))
        assertEquals(emptyList(), engine.missing(athlete))
    }

    // Version 32: a training plan that is not built from Plan-rules.md (e.g. the previously imported 5k-2026, recorded for
    // the athlete before version 31) is not used; SVC-01 builds a new one from the rules.
    @Test
    fun `A training plan not built by the rules is not used, and SVC-01 builds a new one - version 32`() {
        val legacy = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("legacy"), NOVEMBER_2_2026, weeks = 12, workouts = listOf(TestTrainingPlans.workout(1, 1)))
        trainingPlans.record(legacy.copy(weeks = legacy.weeks.map { it.copy(role = null, phase = null) }), athlete)
        assertNull(trainingPlans.ofAthlete(athlete))

        val plan = created()
        assertTrue(plan.id != legacy.id)
        assertTrue(plan.weeks.all { it.role != null })
    }

    // Automation, Scenario: The training plan is updated when the zones change
    @Test
    fun `The training plan is updated when the zones change - SVC-01 performs CMD-01 and records EVT-02 with pace from LT pace 4-25`() {
        val plan = created()
        // Given EVT-08 "Athlete zones calculated" has been recorded with new zones (Feature-002 EVT-05)
        setLt(ltPace = 265)

        // When SVC-01 "Training plan engine" reacts
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        // Then CMD-01 "Calculate workouts" is performed, and EVT-02 "Training plan updated" is recorded
        assertEquals(listOf(TrainingPlanUpdated.TYPE, TrainingPlanUpdated.TYPE), eventStore.readStream(TrainingPlans.streamId(plan.id)).map { it.type })
        val updated = updated(plan)
        // Easy runs follow the easy/long zone from the new LT pace: LT pace + 1:00 to + 1:30.
        val easy = updated.workouts.first { it.type == WorkoutType.EASY }
        assertEquals("5:25–5:55", easy.pace)
        // Sub-threshold: LT pace + 5–10″.
        val pyramid = updated.workouts.first { it.title.startsWith("Pyramid") }
        assertEquals("4:30–4:35", pyramid.pace)
        // AGG-02: the zones are not stored on the workout, only the step's zone.
        assertFalse(eventStore.readStream(TrainingPlans.streamId(plan.id)).last().data.contains("ltPace"))
    }

    // Automation, Scenario: The plan is recalculated when the primary goal is removed, and the rule: "With the standard goal
    // "Run longer" (Feature-006) the plan has no race-specific phase and no taper."
    @Test
    fun `The plan is recalculated when the primary goal is removed - Run longer has no race-specific phase and no taper`() {
        val plan = created()
        // Given EVT-11 "Primary goal removed" has been recorded (Feature-006 EVT-04, then EVT-05 "Run longer")
        goalsService.removePrimaryGoal(athlete)

        // When SVC-01 "Training plan engine" reacts
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        // Then EVT-02 "Training plan updated" is recorded for the goal "Run longer" – once for EVT-04 and EVT-05
        assertEquals(2, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)
        val updated = updated(plan)
        assertEquals(PrimaryGoal(GoalDistance.RUN_LONGER, null, JANUARY_23_2027), updated.primaryGoal)
        assertTrue(updated.weeks.none { it.race })
        assertTrue(updated.workouts.none { it.type == WorkoutType.RACE })
        assertTrue(updated.weeks.all { it.phase == Phase.GENERAL })
    }

    // Views, Scenario: A test race replaces the quality workout of its week
    @Test
    fun `A test race replaces the quality workout of its week - Tuesday 1 December 2026 is the mile test and Wednesday a recovery day`() {
        val plan = created()
        // Given EVT-10 "Test races planned" has been recorded with One mile on Tuesday 1 December 2026
        planTestRaces(GoalDistance.ONE_MILE to DECEMBER_1_2026)

        // When SVC-01 "Training plan engine" performs CMD-01 "Calculate workouts"
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        val updated = updated(plan)
        // Then Tuesday 1 December 2026 is the one-mile test race (Training-Race.md) instead of the Speed workout
        assertEquals(listOf(WorkoutType.TEST_RACE to "Test race: One mile"), updated.allOn(DECEMBER_1_2026).map { it.type to it.title })
        // And Wednesday 2 December 2026 is a recovery day (rest the day after the test)
        assertEquals(emptyList(), updated.allOn(DECEMBER_1_2026.plusDays(1)))
        // Training-Recovery.md: the first quality workout on day 3 after (Friday) at the earliest, so Thursday's threshold workout is an easy run.
        assertEquals(listOf(WorkoutType.EASY), updated.allOn(DECEMBER_1_2026.plusDays(2)).map { it.type })
        assertEquals("Test race: One mile", updated.weeks[4].label)
    }

    // Rules: "A recalculation starts the next Monday; the current week is not changed … Completed and past workouts are never
    // changed." and "Each workout has its own ID … a recalculation keeps the completions." (R-90, R-92, R-99)
    @Test
    fun `A 10 km goal rebuilds the plan from next Monday and keeps past and completed workouts - SVC-01`() {
        val plan = created()
        val completed = plan.on(LocalDate.of(2026, 11, 26))
        completeWorkoutService.markWorkoutCompleted(plan.id, completed.id)
        setPrimaryGoal(GoalDistance.TEN_KM, JANUARY_23_2027)

        // Wednesday 11 November 2026: the recalculation starts Monday 16 November.
        assertTrue(engine.reactToStimuli(athlete, LocalDate.of(2026, 11, 11)))

        val updated = updated(plan)
        assertEquals(plan.id, updated.id)
        assertEquals(plan.workouts.filter { it.week <= 2 }, updated.workouts.filter { it.week <= 2 })
        assertEquals(completed, updated.workout(completed.id))
        val race = updated.on(JANUARY_23_2027)
        assertEquals(WorkoutType.RACE to "Goal race: 10 km", race.type to race.title)
        val report = checkNotNull(updated.qualityReport)
        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-12" }.status)
        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-27" }.status)
        val view = checkNotNull(views.find(plan.id, LocalDate.of(2026, 11, 26)))
        assertTrue(view.weeks[3].days[3].workout!!.completed)
        // R-99: a new calculation with the same input gives the same workouts with the same IDs.
        profileService.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(31)))
        assertTrue(engine.reactToStimuli(athlete, LocalDate.of(2026, 11, 11)))
        assertEquals(updated.workouts.map { it.id }, updated(plan).workouts.map { it.id })
    }

    // Automation, Scenario: The plan is recalculated when Plan start moves (R-90a)
    @Test
    fun `The plan is recalculated when Plan start moves - EVT-12 on Monday 9 November 2026 builds the week of 9 November`() {
        profile()
        // Given the training plan runs from Monday 16 November 2026 to Saturday 23 January 2027
        goalsService.setPrimaryGoal(athlete, SetPrimaryGoal(GoalDistance.FIVE_KM.name, null, JANUARY_23_2027.toString()), NOVEMBER_9_2026)
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_9_2026))
        val plan = checkNotNull(trainingPlans.ofAthlete(athlete)).trainingPlan
        assertEquals(NOVEMBER_16_2026, plan.start)

        // When EVT-12 "Plan start set" has been recorded on Monday 9 November 2026 with Monday 9 November 2026
        goalsService.setPlanStart(athlete, SetPlanStart(NOVEMBER_9_2026.toString()), NOVEMBER_9_2026)
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_9_2026))

        // Then the training plan runs from Monday 9 November 2026 with workouts in the week of 9 November 2026
        val updated = updated(plan)
        assertEquals(plan.id, updated.id)
        assertEquals(NOVEMBER_9_2026, updated.start)
        assertTrue(updated.workouts.any { it.week == 1 })
        assertEquals(11, updated.weeks.size)
        assertEquals(JANUARY_23_2027, updated.workouts.maxOf { updated.dateOf(it.week, it.day) })
        assertEquals(emptyList(), checkNotNull(updated.qualityReport).failedRequirements())
    }

    // R-90a: "Workouts before the new Plan start are no longer part of the plan."
    @Test
    fun `A later Plan start leaves out the workouts before it - SVC-01`() {
        val plan = created()
        goalsService.setPlanStart(athlete, SetPlanStart(NOVEMBER_16_2026.toString()), NOVEMBER_11_2026)

        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_11_2026))

        val updated = updated(plan)
        assertEquals(NOVEMBER_16_2026, updated.start)
        assertTrue(updated.workouts.all { updated.dateOf(it.week, it.day) >= NOVEMBER_16_2026 })
        assertTrue(updated.workouts.any { it.week == 1 })
        assertEquals(JANUARY_23_2027, updated.workouts.maxOf { updated.dateOf(it.week, it.day) })
    }

    // R-20: a calculated weekly distance never raises the plan; the start volume stays locked.
    @Test
    fun `A higher calculated weekly distance does not change the plan - R-20 the start volume is locked`() {
        val plan = created()
        assertEquals(31, plan.startVolume)
        profiles.append(athlete, profiles.load(athlete).version, WeeklyDistanceCalculated.TYPE, WeeklyDistanceCalculated(BigDecimal(45), 2))

        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_18_2026))

        val updated = updated(plan)
        assertEquals(31, updated.startVolume)
        assertEquals(plan.weeks.map { it.volume }, updated.weeks.map { it.volume })
    }

    // R-27: run less than 80 % of the planned volume in the latest 2 complete weeks, and the plan adapts down from next Monday.
    @Test
    fun `The plan adapts down when the athlete runs less than planned - R-27 builds the weeks from next Monday from the calculated weekly distance`() {
        val plan = created()
        profiles.append(athlete, profiles.load(athlete).version, WeeklyDistanceCalculated.TYPE, WeeklyDistanceCalculated(BigDecimal(20), 2))

        // Wednesday 18 November 2026: weeks 1 and 2 are complete, and nothing was run in them.
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_18_2026))

        val updated = updated(plan)
        assertEquals(31, updated.startVolume)
        // The weeks before next Monday are kept; from week 4 the volume is lower.
        assertEquals(plan.weeks.take(3).map { it.volume }, updated.weeks.take(3).map { it.volume })
        assertTrue(checkNotNull(updated.weeks[3].volume) < checkNotNull(plan.weeks[3].volume))
    }

    // Rule: "If one save records several Events that trigger SVC-01, the training plan is calculated once, after the last
    // of them." (B6)
    @Test
    fun `One save with several stimuli gives one calculation - EVT-08, EVT-06 and EVT-07 give one EVT-02`() {
        val plan = created()
        setLt(ltPace = 265)
        profileService.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(30)))
        profileService.setAvailableDays(athlete, SetAvailableDays(TestTrainingPlans.WEEK.map { AvailableDayInput(it.day, it.focus) }))

        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertFalse(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        assertEquals(2, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)
    }

    // Rule: "When the primary goal is removed, the training plan is calculated after the default goal "Run longer" has been set."
    @Test
    fun `After EVT-11 the training plan is calculated when Run longer has been set - Feature-006 EVT-05`() {
        val plan = created()
        val goal = goals.load(athlete)
        goals.append(athlete, goal.version, PrimaryGoalRemoved.TYPE, PrimaryGoalRemoved(GoalDistance.FIVE_KM, null, JANUARY_23_2027))

        assertFalse(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertEquals(1, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)

        setDefaultGoal.setPrimaryGoal(athlete, JANUARY_23_2027)
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertEquals(GoalDistance.RUN_LONGER, updated(plan).primaryGoal?.distance)
    }

    // VIEW-01 (Feature-004): without a training plan GET answers 204, and what the athlete is missing can be fetched. A user
    // who is not an athlete has no training plan.
    @Test
    fun `GET training-plan answers 204 without a plan and tells what is missing - Feature-004 VIEW-01`() {
        mockMvc.get("/api/training-plan?date=$NOVEMBER_1_2026") { with(user("nobody@example.com")) }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/training-plan/missing") { with(user("nobody@example.com")) }.andExpect {
            status { isOk() }
            content { json("[]") }
        }
        val missing = engine.missing(Athletes.PREDEFINED)
        mockMvc.get("/api/training-plan/missing") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(missing.size) }
        }
    }

    // The dialogs in Profile and Goals say that the training plan is being calculated, and the web app fetches it again, so
    // Today and Plan show the new plan; without a plan Today says what is missing.
    @Test
    fun `The web app fetches the training plan again after a save and shows what is missing without a plan`() {
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("The training plan is being calculated.")) }
            content { string(containsString("function reloadPlan()")) }
            content { string(containsString("No training plan yet")) }
        }
    }

    // GET /api/training-plan lets SVC-01 react once to a Save before the plan is shown (B6).
    @Test
    fun `GET training-plan shows the plan after SVC-01 has reacted once to a save - Feature-004 VIEW-01`() {
        // The predefined athlete is shared with other test classes; its test races are removed so the goal can be set (Feature-006).
        mockMvc.post("/api/goals/plan-test-races") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"testRaces":[]}"""
        }.andExpect { status { isNoContent() } }
        mockMvc.post("/api/goals/set-primary-goal") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"distance":"FIVE_KM","date":"$JANUARY_23_2027"}"""
        }.andExpect { status { isNoContent() } }
        mockMvc.post("/api/athlete-running-profile/set-available-days") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"days":[{"day":"TUESDAY","focus":"SPEED"},{"day":"THURSDAY","focus":"THRESHOLD_TEMPO"},{"day":"SATURDAY","focus":"LONG_RUN"},{"day":"SUNDAY","focus":"EASY_RUN"}]}"""
        }.andExpect { status { isNoContent() } }

        mockMvc.get("/api/training-plan?date=$NOVEMBER_1_2026") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.qualityReport.checks[0].id") { value("K-01") }
        }
        val stream = TrainingPlans.streamId(checkNotNull(trainingPlans.ofAthlete(Athletes.PREDEFINED)).trainingPlan.id)
        mockMvc.get("/api/training-plan?date=$NOVEMBER_1_2026") { with(athlete()) }.andExpect { status { isOk() } }
        assertEquals(1, eventStore.readStream(stream).size)
    }

    /** The athlete's running profile: LT HR 169, LT pace 4:29/km, max HR 189, 31 km per week and the test week. */
    private fun profile() {
        setLt(ltPace = 269)
        profileService.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(31)))
        profileService.setAvailableDays(athlete, SetAvailableDays(TestTrainingPlans.WEEK.map { AvailableDayInput(it.day, it.focus) }))
    }

    /** The athlete's training plan towards 5 km on Saturday 23 January 2027, created on Wednesday 28 October 2026. */
    private fun created(): TrainingPlan {
        profile()
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        assertTrue(engine.reactToStimuli(athlete, OCTOBER_28_2026))
        return checkNotNull(trainingPlans.ofAthlete(athlete)).trainingPlan
    }

    private fun setLt(ltPace: Int) =
        profileService.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(ltPace), BigDecimal(189)))

    private fun setPrimaryGoal(distance: GoalDistance, date: LocalDate) =
        goalsService.setPrimaryGoal(athlete, SetPrimaryGoal(distance.name, null, date.toString()), OCTOBER_28_2026)

    private fun planTestRaces(vararg testRaces: Pair<GoalDistance, LocalDate>) =
        goalsService.planTestRaces(athlete, PlanTestRaces(testRaces.map { (distance, date) -> TestRaceInput(distance.name, date.toString()) }))

    private fun updated(plan: TrainingPlan): TrainingPlan = checkNotNull(trainingPlans.find(plan.id))

    private fun TrainingPlan.allOn(date: LocalDate): List<Workout> = workouts.filter { dateOf(it.week, it.day) == date }

    private fun TrainingPlan.on(date: LocalDate): Workout = allOn(date).first()

    private companion object {
        val OCTOBER_28_2026: LocalDate = LocalDate.of(2026, 10, 28)
        val NOVEMBER_1_2026: LocalDate = LocalDate.of(2026, 11, 1)
        val NOVEMBER_2_2026: LocalDate = LocalDate.of(2026, 11, 2)
        val NOVEMBER_9_2026: LocalDate = LocalDate.of(2026, 11, 9)
        val NOVEMBER_11_2026: LocalDate = LocalDate.of(2026, 11, 11)
        val NOVEMBER_16_2026: LocalDate = LocalDate.of(2026, 11, 16)
        val NOVEMBER_18_2026: LocalDate = LocalDate.of(2026, 11, 18)
        val DECEMBER_1_2026: LocalDate = LocalDate.of(2026, 12, 1)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
    }
}
