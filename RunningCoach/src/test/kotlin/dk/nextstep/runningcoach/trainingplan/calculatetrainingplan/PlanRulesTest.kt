package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * Feature-003 built from scratch following TrainingParadigme/Plan-rules.md: CMD-02 (blocks, phases, roles and weekly
 * volume, R-01 to R-26), CMD-01 (days, races, recovery, distribution and choice of workouts, R-30 to R-72) and the paradigm
 * checks (K-01 to K-27, sections 12–14). A pure calculation without Spring and database.
 */
class PlanRulesTest {

    // R-10 to R-14 and R-20 to R-25 with start volume 25 km (Feature-002: the predefined athlete's weekly distance).
    @Test
    fun `12 weeks to a 5 km race - three blocks of 3 load weeks and a deload, the last ending with the race week - CMD-02`() {
        val planned = PlanWeeks.plan(12, GoalDistance.FIVE_KM, 25)

        val load = listOf(WeekRole.LOAD_1, WeekRole.LOAD_2, WeekRole.LOAD_3)
        assertEquals(load + WeekRole.DELOAD + load + WeekRole.DELOAD + load + WeekRole.RACE_WEEK, planned.weeks.map { it.role })
        // P-02: 12 weeks give 2 blocks of sharpening (the paradigm: 6–8 weeks).
        assertEquals(List(4) { Phase.GENERAL } + List(8) { Phase.SHARPENING }, planned.weeks.map { it.phase })
        assertEquals(listOf("General phase", "Sharpening for 5 km", "Sharpening for 5 km"), planned.blocks.map { it.name })
        // +10 % rounded down, cap 25 × 1.4 = 35, deload −20 %, the week after deload as the last load week, race week 75 % of 35.
        assertEquals(listOf(25, 27, 29, 23, 29, 31, 34, 27, 34, 35, 35, 26), planned.weeks.map { it.targetKm })
    }

    // R-13: surplus weeks at the front are run-in with the start volume.
    @Test
    fun `14 weeks give two run-in weeks before three blocks - R-13`() {
        val planned = PlanWeeks.plan(14, GoalDistance.TEN_KM, 30)

        assertEquals(listOf(WeekRole.RUN_IN, WeekRole.RUN_IN, WeekRole.LOAD_1), planned.weeks.take(3).map { it.role })
        assertEquals(listOf(30, 30, 30), planned.weeks.take(3).map { it.targetKm })
        assertEquals("Run-in", planned.blocks.first().name)
        assertEquals(WeekRole.RACE_WEEK, planned.weeks.last().role)
    }

    // R-16: "Run longer" has no sharpening and no race week.
    @Test
    fun `Run longer has no sharpening and no race week - R-16`() {
        val planned = PlanWeeks.plan(12, GoalDistance.RUN_LONGER, 25)

        assertTrue(planned.weeks.none { it.role == WeekRole.RACE_WEEK })
        assertTrue(planned.weeks.all { it.phase == Phase.GENERAL })
        assertEquals(WeekRole.DELOAD, planned.weeks.last().role)
    }

    // The reference plan: 5 km on Saturday 23 January 2027 from Monday 2 November 2026 with the test week.
    @Test
    fun `The reference plan to 5 km on 23 January 2027 meets every requirement and ends with the race - K-01 to K-12`() {
        val (plan, report) = build(PlanGoal(GoalDistance.FIVE_KM, 5.0, JANUARY_23_2027), weeklyKm = 25)

        assertEquals(emptyList(), report.failedRequirements())
        assertEquals(12, plan.weeks.size)
        val race = plan.workouts.maxBy { plan.dateOf(it.week, it.day) }
        assertEquals(WorkoutType.RACE to JANUARY_23_2027, race.type to plan.dateOf(race.week, race.day))
        assertEquals("Goal race: 5 km", race.title)
        assertEquals("Training-Race.md" to "5 km", race.definition to race.variant)
        // Each workout records its definition and variant (AGG-02).
        assertTrue(plan.workouts.all { it.definition != null && it.variant != null })
        // The rotation on the threshold/tempo day (Thursday) in block 1: pyramid, tempo, 20 × 400 and the deload pyramid.
        assertEquals(
            listOf("Training-Pyramid.md", "Training-Tempo.md", "Training-20x400.md", "Training-Pyramid.md"),
            (1..4).map { week -> plan.workouts.single { it.week == week && it.day == 3 }.definition },
        )
        // The speed day (Tuesday): 10-20-30 with 2, 2 and 3 blocks in block 1 (Training-10-20-30.md, Role of the week).
        assertEquals(listOf("2 × 10-20-30", "2 × 10-20-30", "3 × 10-20-30"), (1..3).map { week -> plan.workouts.single { it.week == week && it.day == 1 }.title })
        // The race week: 3 × 3′ at threshold as maintenance, and no long run (the goal race takes its place).
        assertEquals("Threshold 3 × 3′", plan.workouts.single { it.week == 12 && it.day == 3 }.title)
        assertTrue(plan.workouts.none { it.week == 12 && it.type == WorkoutType.LONG_RUN })
        // The report has all 20 paradigm checks and the distribution over zones for each week.
        assertEquals(20, report.checks.size)
        assertEquals(12, report.intensity.size)
    }

    // R-32, R-33 and R-71: the test race takes the quality workout's place; the day before is easy; the recovery follows Training-Recovery.md.
    @Test
    fun `A 10 km test race on Sunday 13 December 2026 replaces the week's first quality workout, and three recovery days follow - R-32, R-71`() {
        val sunday = LocalDate.of(2026, 12, 13)
        val (plan, report) = build(PlanGoal(GoalDistance.FIVE_KM, 5.0, JANUARY_23_2027), testRaces = listOf(TestRace(GoalDistance.TEN_KM, sunday)))

        val index = plan.dayIndex(sunday).toInt()
        fun on(i: Int) = plan.workouts.filter { (it.week - 1) * 7 + it.day == i }
        assertEquals(listOf(WorkoutType.TEST_RACE to "Test race: 10 km"), on(index).map { it.type to it.title })
        assertEquals("Training-Race.md" to "10 km", on(index).single().definition to on(index).single().variant)
        // Sunday has no quality workout, so the week's first (Tuesday's speed workout) is removed; Saturday's long run becomes rest.
        assertTrue(on(index - 5).none { it.type == WorkoutType.SPEED })
        assertTrue(on(index - 1).none { it.type == WorkoutType.LONG_RUN })
        // 10 km: 3 recovery days (Monday rest, then only recovery runs), the first quality workout on day 5 (Friday) at the earliest.
        assertEquals(emptyList(), on(index + 1))
        assertTrue((index + 2..index + 3).all { i -> on(i).all { it.type == WorkoutType.RECOVERY } })
        assertTrue(on(index + 4).none { it.type in ParadigmChecks.QUALITY })
        assertEquals(emptyList(), report.failedRequirements())
    }

    // R-99: the same input always gives the same plan, also the same IDs.
    @Test
    fun `The same input gives the same plan - R-99`() {
        val goal = PlanGoal(GoalDistance.HALF_MARATHON, 21.0975, LocalDate.of(2027, 3, 14))
        assertEquals(build(goal).first, build(goal).first)
    }

    // K-02 and R-53: a threshold workout above 10 % of weekly volume is run as sub-threshold or in a shorter variant.
    @Test
    fun `Threshold work is dosed to at most 10 percent of the weekly volume - K-02, R-53`() {
        val (plan, report) = build(PlanGoal(GoalDistance.TEN_KM, 10.0, JANUARY_23_2027), weeklyKm = 20)

        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-02" }.status)
        val threshold = plan.workouts.filter { it.type == WorkoutType.THRESHOLD }
        assertTrue(threshold.isNotEmpty())
        assertTrue(threshold.all { w -> ParadigmChecks.thresholdKm(w) <= plan.weeks[w.week - 1].volume!!.toDouble() * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 })
        assertTrue(report.repairs.any { "R-53" in it })
    }

    // Plan-rules.md, section 14, item 2: random input must always meet every requirement (K-01 to K-12).
    @Test
    fun `Every requirement holds in 500 plans with random weeks, volumes, days, goals and test races - section 14`() {
        val random = Random(2026)
        val failures = mutableListOf<String>()
        repeat(500) { n ->
            val weeks = random.nextInt(4, 31)
            val goalDate = START.plusDays(weeks * 7L - 1 - random.nextInt(0, 7))
            val distance = DISTANCES.random(random)
            val km = when (distance) {
                GoalDistance.RUN_LONGER -> null
                GoalDistance.DISTANCE_IN_KM -> random.nextInt(3, 30).toDouble()
                else -> checkNotNull(distance.km).toDouble()
            }
            val days = availableDays(random)
            val tests = testRaces(random, weeks)
            val (_, report) = build(PlanGoal(distance, km, goalDate), weeklyKm = random.nextInt(8, 80), testRaces = tests, days = days)
            report.failedRequirements().forEach { failures += "plan $n ($weeks weeks, $distance, $days, $tests): ${it.id} week ${it.weeks}" }
        }
        assertEquals(emptyList(), failures.take(5), "${failures.size} requirements are not met")
    }

    /** Available days as Feature-002 allows them: at most 2 quality days, never on consecutive days (not Sunday → Monday either). */
    private fun availableDays(random: Random): List<AvailableDay> {
        val days = mutableListOf<AvailableDay>()
        for (day in DayOfWeek.entries) {
            if (random.nextInt(10) < 2) continue
            var focus = TrainingFocus.entries.random(random)
            val before = days.lastOrNull()?.takeIf { it.day.value == day.value - 1 }
            if (focus.quality && (before?.focus?.quality == true || days.count { it.focus.quality } >= 2)) focus = TrainingFocus.EASY_RUN
            if (focus.quality && day == DayOfWeek.SUNDAY && days.firstOrNull()?.let { it.day == DayOfWeek.MONDAY && it.focus.quality } == true) focus = TrainingFocus.EASY_RUN
            days += AvailableDay(day, focus, random.nextBoolean())
        }
        return days
    }

    /** Test races as the athlete plans them: at most 2, at least 3 weeks apart, not in the last 2 weeks. */
    private fun testRaces(random: Random, weeks: Int): List<TestRace> {
        val tests = mutableListOf<TestRace>()
        repeat(random.nextInt(0, 3)) {
            val date = START.plusDays(random.nextLong(0, maxOf(1L, weeks * 7L - 14)))
            if (tests.all { abs(ChronoUnit.DAYS.between(it.date, date)) >= 21 }) tests += TestRace(TEST_DISTANCES.random(random), date)
        }
        return tests
    }

    // R-70 and R-73: a distance in whole km is built for that distance, with the variant of its distance group (Training-Race.md).
    @Test
    fun `A goal of 12 km is a 12 km race with the variant 10 km and the recovery of the 10 km group - R-73`() {
        val (plan, _) = build(PlanGoal(GoalDistance.DISTANCE_IN_KM, 12.0, JANUARY_23_2027))

        val race = plan.workouts.maxBy { plan.dateOf(it.week, it.day) }
        assertEquals("Goal race: 12 km", race.title)
        assertEquals("Training-Race.md" to "10 km", race.definition to race.variant)
        assertTrue(race.steps.any { it.duration == "12 km" })
        assertEquals(PlanRules.Recovery(3, 5), PlanRules.recovery(GoalDistance.DISTANCE_IN_KM, 12.0))
    }

    // Training-Race.md: the marathon is a variant of its own with a short warm-up and no strides.
    @Test
    fun `A marathon goal ends with the marathon race from Training-Race - variant Marathon without strides`() {
        val (plan, _) = build(PlanGoal(GoalDistance.MARATHON, 42.195, LocalDate.of(2027, 4, 18)), weeklyKm = 45)

        val race = plan.workouts.maxBy { plan.dateOf(it.week, it.day) }
        assertEquals(WorkoutType.RACE, race.type)
        assertEquals("Training-Race.md" to "Marathon", race.definition to race.variant)
        assertTrue(race.steps.none { it.repeat != null })
        assertEquals(PlanRules.Recovery(7, 15), PlanRules.recovery(GoalDistance.MARATHON, null))
        assertEquals(GoalDistance.MARATHON, GoalDistance.group(GoalDistance.DISTANCE_IN_KM, 35.0))
        // 43–100 km is the Ultra group, with its own variant and recovery (Training-Race.md, Training-Recovery.md).
        assertEquals(GoalDistance.ULTRA, GoalDistance.group(GoalDistance.DISTANCE_IN_KM, 100.0))
        assertEquals(PlanRules.Recovery(10, 22), PlanRules.recovery(GoalDistance.DISTANCE_IN_KM, 100.0))
    }

    private fun build(
        goal: PlanGoal,
        weeklyKm: Int = 25,
        testRaces: List<TestRace> = emptyList(),
        days: List<AvailableDay> = TestTrainingPlans.WEEK,
    ): Pair<TrainingPlan, QualityReport> {
        val build = BuildTrainingPlan("test-plan", START, goal, testRaces, days, weeklyKm, TestTrainingPlans.ZONES)
        val plan = build.build()
        return plan to ParadigmChecks(plan, TestTrainingPlans.ZONES, testRaces, days).report(build.repairs, build.notes, null, emptyList())
    }

    private companion object {
        val START: LocalDate = LocalDate.of(2026, 11, 2)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
        val DISTANCES = listOf(GoalDistance.ONE_MILE, GoalDistance.FIVE_KM, GoalDistance.TEN_KM, GoalDistance.HALF_MARATHON, GoalDistance.RUN_LONGER, GoalDistance.DISTANCE_IN_KM)
        val TEST_DISTANCES = listOf(GoalDistance.ONE_MILE, GoalDistance.FIVE_KM, GoalDistance.TEN_KM, GoalDistance.HALF_MARATHON)
    }
}
