package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.athleteprofile.managegoals.PlanTestRaces
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalRemoved
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetDefaultGoal
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetPrimaryGoal
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRaceInput
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDayInput
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetAvailableDays
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetCurrentWeeklyDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.TrainingPlanViews
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.DayOfWeek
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

/**
 * Feature-003 "Calculate training plan": SVC-01 "Training plan engine" → CMD-02 "Plan blocks and weeks" og CMD-01
 * "Calculate workouts" → EVT-02 "Training plan updated", scenarierne i sektion 7 og 9 og reglerne i sektion 7.
 *
 * Med 5k-2026's eget løb som mål (resolved question 9) genberegnes pace og HR i den importerede training plan, og testløb
 * placeres efter reglerne. Andre mål og det første mål bygger planen fra bunden efter Plan-regler.md (resolved question
 * 11); de regler testes uden database i PlanRulesTest. Hver test har sin egen atlet med sin egen kopi af den importerede
 * 5k-2026 (start mandag 2. november 2026) og giver SVC-01 dagens dato, så datoerne er de samme som i scenarierne. Stimuli
 * kommer fra Feature-002 og Feature-006's egne kommandoer.
 */
class CalculateTrainingPlanTest : IntegrationTest() {

    @Autowired
    private lateinit var engine: TrainingPlanEngine

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var trainingPlanImport: TrainingPlanImport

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

    private val athlete = Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))

    /** Atletens training plan: den importerede 5k-2026 under et nyt ID, gemt for atleten (den importerede udgave). */
    private val imported: TrainingPlan by lazy {
        trainingPlanImport.seedTrainingPlan().copy(id = TestTrainingPlans.uniqueId("5k-2026")).also { trainingPlans.record(it, athlete) }
    }

    // Automation, Scenario: The training plan is updated when the zones change
    @Test
    fun `The training plan is updated when the zones change - SVC-01 performs CMD-01 and records EVT-02 with pace from LT pace 4-25`() {
        val plan = imported
        // Given EVT-08 "Athlete zones calculated" has been recorded with new zones (Feature-002 EVT-05)
        setLt(ltPace = 265)

        // When SVC-01 "Training plan engine" reacts
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        // Then CMD-01 "Calculate workouts" is performed, and EVT-02 "Training plan updated" is recorded
        assertEquals(listOf(TrainingPlanUpdated.TYPE, TrainingPlanUpdated.TYPE), eventStore.readStream(TrainingPlans.streamId(plan.id)).map { it.type })
        val updated = updated(plan)
        val pyramid = updated.on(DECEMBER_1_2026.plusDays(2))
        assertEquals("Pyramide 2-4-6-4-2", pyramid.title)
        assertEquals("4:20–4:30" to "162–169", pyramid.pace to pyramid.hr)
        assertEquals("OP + 2-4-6-4-2 min @4:20–4:30 (2′ @4:10–4:15), puls 162–169, 60″ jog + NL", pyramid.summary)
        assertEquals(listOf("EASY_LONG", "SHORT_THRESHOLD_PIECES", "RECOVERY", "THRESHOLD"), pyramid.steps.take(4).map { it.zone })
        assertEquals(listOf("5:41–6:11", "4:10–4:15", "6:26–6:56", "4:20–4:30"), pyramid.steps.take(4).map { it.pace })
        // AGG-02: zonerne gemmes ikke på workouten, kun trinets zone.
        assertFalse(eventStore.readStream(TrainingPlans.streamId(plan.id)).last().data.contains("ltPace"))
    }

    // Automation, Scenario: The training plan is created when the first goal is set (resolved question 11: efter Plan-regler.md)
    @Test
    fun `The training plan is created when the first goal is set - SVC-01 performs CMD-01, the plan runs from 2 November 2026 to 23 January 2027, and EVT-02 is recorded`() {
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
        // Planen er kontrolleret mod paradigmet og har en kvalitetsrapport (R-110).
        val report = checkNotNull(plan.qualityReport)
        assertEquals(emptyList(), report.failedRequirements())
        // En genberegning uden nye stimuli gemmer intet nyt EVT-02.
        assertFalse(engine.reactToStimuli(athlete, OCTOBER_28_2026))
    }

    // Resolved question 11: et andet mål end den importerede plans løb bygger planen fra bunden fra næste mandag (R-90, R-92).
    @Test
    fun `A 10 km goal on 23 January 2027 rebuilds the plan from the rules from next Monday and keeps past and completed workouts - SVC-01`() {
        val plan = imported
        val completed = plan.on(LocalDate.of(2026, 11, 26))
        completeWorkoutService.markWorkoutCompleted(plan.id, completed.id)
        setPrimaryGoal(GoalDistance.TEN_KM, JANUARY_23_2027)

        // Onsdag 11. november 2026: genberegningen starter mandag 16. november.
        assertTrue(engine.reactToStimuli(athlete, LocalDate.of(2026, 11, 11)))

        val updated = updated(plan)
        assertEquals(plan.id, updated.id)
        assertEquals(plan.workouts.filter { it.week <= 2 }, updated.workouts.filter { it.week <= 2 })
        assertEquals(completed, updated.workout(completed.id))
        val race = updated.on(JANUARY_23_2027)
        assertEquals(WorkoutType.RACE to "Målløb: 10 km", race.type to race.title)
        assertEquals("Training-Race.md", race.definition)
        assertTrue(updated.workouts.filter { updated.dateOf(it.week, it.day) >= LocalDate.of(2026, 11, 16) && it.id != completed.id }.all { it.definition != null })
        val report = checkNotNull(updated.qualityReport)
        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-12" }.status)
        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-27" }.status)
        // R-99: en ny beregning med samme input giver de samme workouts med de samme ID'er.
        profileService.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(20)))
        assertTrue(engine.reactToStimuli(athlete, LocalDate.of(2026, 11, 11)))
        assertEquals(updated.workouts.map { it.id }, updated(plan).workouts.map { it.id })
    }

    // R-110: også den importerede 5k-2026 får en kvalitetsrapport, når den genberegnes.
    @Test
    fun `The imported 5k-2026 gets a quality report when it is recalculated - R-110`() {
        val plan = imported
        setLt(ltPace = 265)

        engine.reactToStimuli(athlete, NOVEMBER_1_2026)

        val report = checkNotNull(updated(plan).qualityReport)
        assertEquals((1..12).map { "K-%02d".format(it) } + (20..27).map { "K-$it" }, report.checks.map { it.id })
        // Den importerede plan registrerer ikke definitionen af sine pas.
        assertEquals(CheckStatus.NOT_MEASURED, report.checks.single { it.id == "K-09" }.status)
        assertEquals(12, report.intensity.size)
    }

    // Plan-regler.md, afsnit 14, punkt 3: referenceplanen 5k-2026. Motoren med samme input skal ligne den inden for tolerancer.
    @Test
    fun `With the input of 5k-2026 the engine builds a plan like 5k-2026 - same week structure, deloads and volume within 20 percent`() {
        val seed = trainingPlanImport.seedTrainingPlan()
        val mileTests = listOf(NOVEMBER_3_2026, DECEMBER_1_2026, LocalDate.of(2026, 12, 29)).map { TestRace(GoalDistance.ONE_MILE, it) }
        val build = BuildTrainingPlan("reference", NOVEMBER_2_2026, PlanGoal(GoalDistance.FIVE_KM, 5.0, JANUARY_23_2027), mileTests, null, 31, ZoneValues.IMPORTED_PLAN)
        val plan = build.build()

        assertEquals(seed.weeks.map { it.deload to it.race }, plan.weeks.map { it.deload to it.race })
        // Paradigmet vinder over 5k-2026: efter mile-testen tirsdag har 5k-2026 et threshold-pas torsdag, men
        // Training-Recovery.md tillader første kvalitetspas tidligst dag 3 efter (fredag). Motoren lægger et roligt løb. Og
        // 5k-2026 har et roligt løb dagen efter målløbet i uge 12, hvor restitutionen siger hvile.
        val seedReport = ParadigmChecks(seed, ZoneValues.IMPORTED_PLAN, mileTests, null).report(emptyList(), emptyList(), null, emptyList())
        assertEquals(listOf(1, 5, 9, 12), seedReport.checks.single { it.id == "K-06" }.weeks)
        assertEquals(listOf(WorkoutType.EASY), plan.workouts.filter { it.week == 1 && it.day == 3 }.map { it.type })
        // 5k-2026's race-uge har 3 kvalitetspas (10-20-30, threshold og løbet); paradigmet tillader 2, så motoren dropper
        // tirsdagens speed-pas (R-32).
        assertEquals(listOf(12), seedReport.checks.single { it.id == "K-01" }.weeks)
        assertEquals(emptyList(), report(plan, build, mileTests).failedRequirements())
        // Ellers samme pastype på hver dag: tirsdag speed eller mile-test, torsdag threshold/tempo, lørdag long run eller løb.
        for (week in 1..12) {
            for (day in listOf(1, 3, 5)) {
                if (day == 3 && week in listOf(1, 5, 9) || day == 1 && week == 12) continue
                fun type(p: TrainingPlan) = p.workouts.firstOrNull { it.week == week && it.day == day && it.type != WorkoutType.MORNING_RUN }?.type?.let(::group)
                assertEquals(type(seed), type(plan), "uge $week dag $day")
            }
        }
        plan.weeks.zip(seed.weeks).forEach { (ours, theirs) ->
            val a = ours.volume!!.toDouble()
            val b = theirs.volume!!.toDouble()
            assertTrue(kotlin.math.abs(a - b) <= b * 0.20, "uge ${ours.number}: $a km mod 5k-2026's $b km")
        }
    }

    private fun report(plan: TrainingPlan, build: BuildTrainingPlan, testRaces: List<TestRace>) =
        ParadigmChecks(plan, ZoneValues.IMPORTED_PLAN, testRaces, PlanRules.DEFAULT_WEEK).report(build.repairs, build.notes, null, emptyList())

    /** Pastypernes grupper i sammenligningen med 5k-2026: speed og test, threshold og tempo, long run og løb. */
    private fun group(type: WorkoutType): String = when (type) {
        WorkoutType.SPEED, WorkoutType.TEST_RACE -> "speed"
        WorkoutType.THRESHOLD, WorkoutType.TEMPO -> "threshold"
        WorkoutType.LONG_RUN, WorkoutType.RACE -> "long"
        else -> type.name
    }

    // Automation, Scenario: The plan is recalculated when the primary goal is removed
    @Test
    fun `The plan is recalculated when the primary goal is removed - SVC-01 performs CMD-02 and CMD-01 and records EVT-02 for Run longer`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        // Given EVT-11 "Primary goal removed" has been recorded (Feature-006 EVT-04, then EVT-05 "Run longer")
        goalsService.removePrimaryGoal(athlete)

        // When SVC-01 "Training plan engine" reacts
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        // Then EVT-02 "Training plan updated" is recorded for the goal "Run longer" – én gang for EVT-02, EVT-04 og EVT-05
        assertEquals(2, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)
        assertEquals(PrimaryGoal(GoalDistance.RUN_LONGER, null, JANUARY_23_2027), updated(plan).primaryGoal)
    }

    // Regel: "With the standard goal "Run longer" (Feature-006) the plan has no race-specific phase and no taper."
    @Test
    fun `With Run longer the plan has no race-specific phase and no taper - CMD-02 plans no race week`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        goalsService.removePrimaryGoal(athlete)

        engine.reactToStimuli(athlete, NOVEMBER_1_2026)

        val updated = updated(plan)
        assertTrue(updated.weeks.none { it.race })
        assertTrue(updated.workouts.none { it.type == WorkoutType.RACE })
        assertTrue(updated.weeks.all { it.phase == Phase.GENERAL })
    }

    // Views, Scenario: A test race replaces the quality workout of its week
    @Test
    fun `A test race replaces the quality workout of its week - Tuesday 1 December 2026 is the mile test and Wednesday a recovery day`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        // Given EVT-10 "Test races planned" has been recorded with One mile on Tuesday 1 December 2026
        planTestRaces(GoalDistance.ONE_MILE to DECEMBER_1_2026)

        // When SVC-01 "Training plan engine" performs CMD-01 "Calculate workouts"
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        val updated = updated(plan)
        // Then Tuesday 1 December 2026 is the mile test instead of the Speed workout
        assertEquals(listOf(WorkoutType.TEST_RACE to TrainingPlanImport.MILE_TEST), updated.allOn(DECEMBER_1_2026).map { it.type to it.title })
        // And Wednesday 2 December 2026 is a recovery day (hvile dagen efter testen)
        assertEquals(emptyList(), updated.allOn(DECEMBER_1_2026.plusDays(1)))
    }

    // Regler: "A test race takes the place of the quality workout of its week, and the day before it is easy or rest." og
    // "After a test race … recovery days first, then no quality workout until the number of days given for the distance".
    @Test
    fun `A mile test on Tuesday 17 November 2026 takes the place of the Speed workout, and the recovery follows Training-Recovery`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        planTestRaces(GoalDistance.ONE_MILE to NOVEMBER_17_2026)

        engine.reactToStimuli(athlete, NOVEMBER_1_2026)

        val updated = updated(plan)
        val week3 = plan.workouts.filter { it.week == 3 }
        // Tirsdag: mile-testen i stedet for 3 × 10-20-30. Mandag (dagen før) har kun et morgenløb.
        assertEquals(listOf(WorkoutType.TEST_RACE to TrainingPlanImport.MILE_TEST), updated.allOn(NOVEMBER_17_2026).map { it.type to it.title })
        assertEquals(listOf(WorkoutType.MORNING_RUN), updated.allOn(NOVEMBER_17_2026.minusDays(1)).map { it.type })
        // One mile: 1 recovery-dag (onsdag er hvile), første kvalitetspas tidligst dag 3 (fredag).
        assertEquals(emptyList(), updated.allOn(NOVEMBER_17_2026.plusDays(1)))
        val thursday = updated.allOn(NOVEMBER_17_2026.plusDays(2)).single()
        assertEquals(WorkoutType.EASY to week3.first { it.type == WorkoutType.EASY }.title, thursday.type to thursday.title)
        assertEquals(listOf(WorkoutType.MORNING_RUN), updated.allOn(NOVEMBER_17_2026.plusDays(3)).map { it.type })
        // CMD-02: ugen er en testløbsuge, og ugevolumen er summen af workouts uden morgenløb (7 + 4 + 9,4 + 4,42 = 24,82).
        assertEquals("Mile-test", updated.weeks[2].label)
        assertEquals(BigDecimal(25), updated.weeks[2].volume)
        // De importerede mile-tests, atleten ikke har planlagt, giver pladsen tilbage til et speed-pas fra nærmeste
        // uge, der ikke er en deload-uge: uge 2, 6 og 10. Ugerne mister deres Label.
        assertEquals(
            listOf("2 × 10-20-30", "3 × 10-20-30", "4 × 10-20-30"),
            listOf(NOVEMBER_3_2026, DECEMBER_1_2026, DECEMBER_1_2026.plusDays(28)).map { updated.on(it).title },
        )
        assertEquals(listOf(null, null, null), listOf(updated.weeks[0].label, updated.weeks[4].label, updated.weeks[8].label))
        // Workouts får det samme ID, hver gang SVC-01 placerer dem.
        assertEquals(thursday.id, CalculateWorkouts(plan, WorkoutZones()).calculate(listOf(TestRace(GoalDistance.ONE_MILE, NOVEMBER_17_2026)), null)
            .single { plan.dateOf(it.week, it.day) == NOVEMBER_17_2026.plusDays(2) }.id)
    }

    // Regel: "The primary goal is the last workout of the plan" og Training-Recovery.md: "Efter målløbet slutter planen med
    // recovery-perioden".
    @Test
    fun `The primary goal 5 km on Saturday 23 January 2027 is the last workout of the plan - CMD-01`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)

        engine.reactToStimuli(athlete, NOVEMBER_1_2026)

        val updated = updated(plan)
        assertEquals(WorkoutType.RACE, updated.on(JANUARY_23_2027).type)
        assertEquals(JANUARY_23_2027, updated.workouts.maxOf { updated.dateOf(it.week, it.day) })
        assertEquals(PrimaryGoal(GoalDistance.FIVE_KM, null, JANUARY_23_2027), updated.primaryGoal)
        // Race-ugen uden søndagens rolige 4 km: 6,3 + 5,28 + 6,7 + 9,5 = 27,78.
        assertEquals(BigDecimal(28), updated.weeks[11].volume)
    }

    // Regel: "Workouts are only built from session types with a definition": 10 km og Half marathon har ingen definitionsfil.
    @Test
    fun `A 10 km test race has no definition and is not placed - CMD-01 keeps the day`() {
        val plan = imported
        val sunday = LocalDate.of(2026, 12, 13)

        val calculation = CalculateWorkouts(plan, WorkoutZones())
        val workouts = calculation.calculate(listOf(TestRace(GoalDistance.TEN_KM, sunday)), PrimaryGoal(GoalDistance.TEN_KM, null, JANUARY_23_2027))

        assertEquals(listOf(TestRace(GoalDistance.TEN_KM, sunday)), calculation.unplaced)
        assertEquals(plan.allOn(sunday).map { it.id }, workouts.filter { plan.dateOf(it.week, it.day) == sunday }.map { it.id })
        // Et andet mål end den importerede plans 5 km kræver nye uger; race-ugen og dens løb bliver.
        assertEquals(WorkoutType.RACE, workouts.single { plan.dateOf(it.week, it.day) == JANUARY_23_2027 }.type)
        assertTrue(workouts.any { plan.dateOf(it.week, it.day) == JANUARY_23_2027.plusDays(1) })
    }

    // Uden et primært mål har atleten ingen planlagte testløb; den importerede plans testløb bliver, og kun pace og HR beregnes.
    @Test
    fun `Without a primary goal the imported test races stay, and only pace and HR are recalculated - CMD-01`() {
        val plan = imported
        setLt(ltPace = 265)

        engine.reactToStimuli(athlete, NOVEMBER_1_2026)

        val updated = updated(plan)
        assertEquals(plan.workouts.map { it.id }, updated.workouts.map { it.id })
        assertEquals(plan.weeks, updated.weeks)
        assertEquals("3:51–4:01", updated.on(DECEMBER_1_2026).pace)
        assertEquals(WorkoutType.EASY, updated.on(DECEMBER_1_2026.plusDays(1)).type)
        assertNull(updated.primaryGoal)
    }

    // Regler: "A recalculation starts the next Monday; the current week is not changed … Completed and past workouts are never
    // changed." og "Each workout has its own ID … a recalculation keeps the completions."
    @Test
    fun `A recalculation starts the next Monday, and completed workouts keep their ID, content and completion - SVC-01, CMD-01`() {
        val plan = imported
        val completed = plan.on(LocalDate.of(2026, 11, 26))
        completeWorkoutService.markWorkoutCompleted(plan.id, completed.id)
        setLt(ltPace = 265)

        // Onsdag 11. november 2026 i uge 2: genberegningen starter mandag 16. november (uge 3).
        engine.reactToStimuli(athlete, LocalDate.of(2026, 11, 11))

        val updated = updated(plan)
        assertEquals(plan.workouts.filter { it.week <= 2 }, updated.workouts.filter { it.week <= 2 })
        assertEquals("4:35", updated.on(LocalDate.of(2026, 11, 19)).pace)
        assertEquals(completed, updated.workout(completed.id))
        assertEquals("5:41–6:11", updated.on(LocalDate.of(2026, 11, 24)).steps[0].pace)
        assertEquals(plan.workouts.map { it.id }, updated.workouts.map { it.id })
        val view = checkNotNull(views.find(plan.id, LocalDate.of(2026, 11, 26)))
        assertTrue(view.weeks[3].days[3].workout!!.completed)
    }

    // Regel: "If one save records several Events that trigger SVC-01, the training plan is calculated once, after the last
    // of them." (B6)
    @Test
    fun `One save with several stimuli gives one calculation - EVT-08, EVT-06 and EVT-07 give one EVT-02`() {
        val plan = imported
        setLt(ltPace = 265)
        profileService.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(30)))
        profileService.setAvailableDays(athlete, SetAvailableDays(listOf(AvailableDayInput(DayOfWeek.TUESDAY, TrainingFocus.SPEED))))

        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertFalse(engine.reactToStimuli(athlete, NOVEMBER_1_2026))

        assertEquals(2, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)
    }

    // Regel: "When the primary goal is removed, the training plan is calculated after the default goal "Run longer" has been set."
    @Test
    fun `After EVT-11 the training plan is calculated when Run longer has been set - Feature-006 EVT-05`() {
        val plan = imported
        setPrimaryGoal(GoalDistance.FIVE_KM, JANUARY_23_2027)
        val goal = goals.load(athlete)
        goals.append(athlete, goal.version, PrimaryGoalRemoved.TYPE, PrimaryGoalRemoved(GoalDistance.FIVE_KM, null, JANUARY_23_2027))

        assertFalse(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertEquals(1, eventStore.readStream(TrainingPlans.streamId(plan.id)).size)

        setDefaultGoal.setPrimaryGoal(athlete, JANUARY_23_2027)
        assertTrue(engine.reactToStimuli(athlete, NOVEMBER_1_2026))
        assertEquals(GoalDistance.RUN_LONGER, updated(plan).primaryGoal?.distance)
    }

    // VIEW-01 (Feature-004) viser training planen, efter SVC-01 har reageret på et Save: én beregning, også når den læses igen.
    @Test
    fun `GET training-plan shows the plan after SVC-01 has reacted once to a save - Feature-004 VIEW-01`() {
        val stream = TrainingPlans.streamId(checkNotNull(trainingPlans.ofAthlete(Athletes.PREDEFINED)).trainingPlan.id)
        mockMvc.post("/api/athlete-running-profile/set-current-weekly-distance") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"weeklyDistance":26}"""
        }.andExpect { status { isNoContent() } }
        val before = eventStore.readStream(stream).size

        mockMvc.get("/api/training-plan?date=$NOVEMBER_1_2026") { with(athlete()) }.andExpect { status { isOk() } }
        mockMvc.get("/api/training-plan?date=$NOVEMBER_1_2026") { with(athlete()) }.andExpect { status { isOk() } }

        assertEquals(before + 1, eventStore.readStream(stream).size)
    }

    // Dialogerne i Profile og Goals siger, at training planen beregnes, og web-appen henter den igen, så Today og Plan viser den.
    @Test
    fun `The web app fetches the training plan again after a save, so Today and Plan show the new plan`() {
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("The training plan is being calculated.")) }
            content { string(containsString("function reloadPlan()")) }
        }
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
        val NOVEMBER_3_2026: LocalDate = LocalDate.of(2026, 11, 3)
        val NOVEMBER_17_2026: LocalDate = LocalDate.of(2026, 11, 17)
        val DECEMBER_1_2026: LocalDate = LocalDate.of(2026, 12, 1)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
    }
}
