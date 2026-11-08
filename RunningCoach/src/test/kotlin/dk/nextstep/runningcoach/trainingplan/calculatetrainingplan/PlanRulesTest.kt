package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * Feature-003 bygget fra bunden efter TrainingParadigme/Plan-regler.md: CMD-02 (blokke, faser, roller og ugevolumen, R-01
 * til R-26), CMD-01 (dage, løb, restitution, fordeling og valg af pas, R-30 til R-72) og paradigme-tjekkene (K-01 til K-27,
 * afsnit 12–14). Ren beregning uden Spring og database.
 */
class PlanRulesTest {

    // R-10 til R-14 og R-20 til R-25 med startvolumen 25 km (Feature-002: den foruddefinerede atlets ugentlige distance).
    @Test
    fun `12 weeks to a 5 km race - three blocks of 3 load weeks and a deload, the last ending with the race week - CMD-02`() {
        val planned = PlanWeeks.plan(12, GoalDistance.FIVE_KM, 25)

        val load = listOf(WeekRole.LOAD_1, WeekRole.LOAD_2, WeekRole.LOAD_3)
        assertEquals(load + WeekRole.DELOAD + load + WeekRole.DELOAD + load + WeekRole.RACE_WEEK, planned.weeks.map { it.role })
        // P-02: 12 uger giver 2 blokke skarpning (paradigmet: 6–8 uger).
        assertEquals(List(4) { Phase.GENERAL } + List(8) { Phase.SHARPENING }, planned.weeks.map { it.phase })
        assertEquals(listOf("Generel fase", "Skarpning mod 5 km", "Skarpning mod 5 km"), planned.blocks.map { it.name })
        // +10 % rundet ned, loft 25 × 1,4 = 35, deload −20 %, ugen efter deload som sidste belastningsuge, race-uge 75 % af 35.
        assertEquals(listOf(25, 27, 29, 23, 29, 31, 34, 27, 34, 35, 35, 26), planned.weeks.map { it.targetKm })
    }

    // R-13: overskydende uger forrest er indkøring med startvolumen.
    @Test
    fun `14 weeks give two run-in weeks before three blocks - R-13`() {
        val planned = PlanWeeks.plan(14, GoalDistance.TEN_KM, 30)

        assertEquals(listOf(WeekRole.RUN_IN, WeekRole.RUN_IN, WeekRole.LOAD_1), planned.weeks.take(3).map { it.role })
        assertEquals(listOf(30, 30, 30), planned.weeks.take(3).map { it.targetKm })
        assertEquals("Indkøring", planned.blocks.first().name)
        assertEquals(WeekRole.RACE_WEEK, planned.weeks.last().role)
    }

    // R-16: "Run longer" har ingen skarpning og ingen race-uge.
    @Test
    fun `Run longer has no sharpening and no race week - R-16`() {
        val planned = PlanWeeks.plan(12, GoalDistance.RUN_LONGER, 25)

        assertTrue(planned.weeks.none { it.role == WeekRole.RACE_WEEK })
        assertTrue(planned.weeks.all { it.phase == Phase.GENERAL })
        assertEquals(WeekRole.DELOAD, planned.weeks.last().role)
    }

    // Referenceplanen: 5 km lørdag 23. januar 2027 fra mandag 2. november 2026 med 5k-2026's ugestruktur.
    @Test
    fun `The reference plan to 5 km on 23 January 2027 meets every requirement and ends with the race - K-01 to K-12`() {
        val (plan, report) = build(PlanGoal(GoalDistance.FIVE_KM, 5.0, JANUARY_23_2027), weeklyKm = 25)

        assertEquals(emptyList(), report.failedRequirements())
        assertEquals(12, plan.weeks.size)
        val race = plan.workouts.maxBy { plan.dateOf(it.week, it.day) }
        assertEquals(WorkoutType.RACE to JANUARY_23_2027, race.type to plan.dateOf(race.week, race.day))
        assertEquals(TrainingPlanImport.FIVE_KM_TEST, race.title)
        // Hvert pas registrerer sin definition og variant (AGG-02).
        assertTrue(plan.workouts.all { it.definition != null && it.variant != null })
        // Rotationen på threshold/tempo-dagen (torsdag) i blok 1: pyramide, tempo, 20 × 400 og deload-pyramiden.
        assertEquals(
            listOf("Training-Pyramid.md", "Training-Tempo.md", "Training-20x400.md", "Training-Pyramid.md"),
            (1..4).map { week -> plan.workouts.single { it.week == week && it.day == 3 }.definition },
        )
        // Speed-dagen (tirsdag): 10-20-30 med 2, 2 og 3 blokke i blok 1 (Training-10-20-30.md, Ugens rolle).
        assertEquals(listOf("2 × 10-20-30", "2 × 10-20-30", "3 × 10-20-30"), (1..3).map { week -> plan.workouts.single { it.week == week && it.day == 1 }.title })
        // Race-ugen: 3 × 3′ i threshold som vedligehold, og ingen long run (målløbet tager pladsen).
        assertEquals("Threshold 3 × 3′", plan.workouts.single { it.week == 12 && it.day == 3 }.title)
        assertTrue(plan.workouts.none { it.week == 12 && it.type == WorkoutType.LONG_RUN })
        // Rapporten har alle 20 paradigme-tjek og fordelingen på zoner for hver uge.
        assertEquals(20, report.checks.size)
        assertEquals(12, report.intensity.size)
    }

    // R-32, R-33 og R-71: testløbet tager kvalitetspassets plads; dagen før er rolig; restitutionen følger Training-Recovery.md.
    @Test
    fun `A 10 km test race on Sunday 13 December 2026 replaces the week's first quality workout, and three recovery days follow - R-32, R-71`() {
        val sunday = LocalDate.of(2026, 12, 13)
        val (plan, report) = build(PlanGoal(GoalDistance.FIVE_KM, 5.0, JANUARY_23_2027), testRaces = listOf(TestRace(GoalDistance.TEN_KM, sunday)))

        val index = plan.dayIndex(sunday).toInt()
        fun on(i: Int) = plan.workouts.filter { (it.week - 1) * 7 + it.day == i }
        assertEquals(listOf(WorkoutType.TEST_RACE to "Testløb: 10 km"), on(index).map { it.type to it.title })
        assertEquals("Training-Race.md" to "10 km", on(index).single().definition to on(index).single().variant)
        // Søndag har intet kvalitetspas, så ugens første (tirsdagens speed-pas) fjernes; lørdagens long run bliver hvile.
        assertTrue(on(index - 5).none { it.type == WorkoutType.SPEED })
        assertTrue(on(index - 1).none { it.type == WorkoutType.LONG_RUN })
        // 10 km: 3 recovery-dage (mandag hvile, derefter kun morgenløb), første kvalitetspas tidligst dag 5 (fredag).
        assertEquals(emptyList(), on(index + 1))
        assertTrue((index + 2..index + 3).all { i -> on(i).all { it.type == WorkoutType.MORNING_RUN } })
        assertTrue(on(index + 4).none { it.type in ParadigmChecks.QUALITY })
        assertEquals(emptyList(), report.failedRequirements())
    }

    // R-99: samme input giver altid samme plan, også samme ID'er.
    @Test
    fun `The same input gives the same plan - R-99`() {
        val goal = PlanGoal(GoalDistance.HALF_MARATHON, 21.0975, LocalDate.of(2027, 3, 14))
        assertEquals(build(goal).first, build(goal).first)
    }

    // K-02 og R-53: et threshold-pas, der er over 10 % af ugevolumen, løbes som sub-threshold eller i en kortere variant.
    @Test
    fun `Threshold work is dosed to at most 10 percent of the weekly volume - K-02, R-53`() {
        val (plan, report) = build(PlanGoal(GoalDistance.TEN_KM, 10.0, JANUARY_23_2027), weeklyKm = 20)

        assertEquals(CheckStatus.MET, report.checks.single { it.id == "K-02" }.status)
        val threshold = plan.workouts.filter { it.type == WorkoutType.THRESHOLD }
        assertTrue(threshold.isNotEmpty())
        assertTrue(threshold.all { w -> ParadigmChecks.thresholdKm(w) <= plan.weeks[w.week - 1].volume!!.toDouble() * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 })
        assertTrue(report.repairs.any { "R-53" in it })
    }

    // Plan-regler.md, afsnit 14, punkt 2: tilfældige input skal altid opfylde alle krav (K-01 til K-12).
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
            report.failedRequirements().forEach { failures += "plan $n ($weeks uger, $distance, $days, $tests): ${it.id} uge ${it.weeks}" }
        }
        assertEquals(emptyList(), failures.take(5), "${failures.size} krav er ikke opfyldt")
    }

    /** Tilgængelige dage, som Feature-002 tillader: højst 2 kvalitetsdage, aldrig på dage i træk (heller ikke søndag → mandag). */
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

    /** Testløb, som atleten planlægger: højst 2, mindst 3 uger imellem, ikke i de sidste 2 uger. */
    private fun testRaces(random: Random, weeks: Int): List<TestRace> {
        val tests = mutableListOf<TestRace>()
        repeat(random.nextInt(0, 3)) {
            val date = START.plusDays(random.nextLong(0, maxOf(1L, weeks * 7L - 14)))
            if (tests.all { abs(ChronoUnit.DAYS.between(it.date, date)) >= 21 }) tests += TestRace(TEST_DISTANCES.random(random), date)
        }
        return tests
    }

    private fun build(
        goal: PlanGoal,
        weeklyKm: Int = 25,
        testRaces: List<TestRace> = emptyList(),
        days: List<AvailableDay> = PlanRules.DEFAULT_WEEK,
    ): Pair<TrainingPlan, QualityReport> {
        val build = BuildTrainingPlan("test-plan", START, goal, testRaces, days, weeklyKm, ZoneValues.IMPORTED_PLAN)
        val plan = build.build()
        return plan to ParadigmChecks(plan, ZoneValues.IMPORTED_PLAN, testRaces, days).report(build.repairs, build.notes, null, emptyList())
    }

    private companion object {
        val START: LocalDate = LocalDate.of(2026, 11, 2)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
        val DISTANCES = listOf(GoalDistance.ONE_MILE, GoalDistance.FIVE_KM, GoalDistance.TEN_KM, GoalDistance.HALF_MARATHON, GoalDistance.RUN_LONGER, GoalDistance.DISTANCE_IN_KM)
        val TEST_DISTANCES = listOf(GoalDistance.ONE_MILE, GoalDistance.FIVE_KM, GoalDistance.TEN_KM, GoalDistance.HALF_MARATHON)
    }
}
