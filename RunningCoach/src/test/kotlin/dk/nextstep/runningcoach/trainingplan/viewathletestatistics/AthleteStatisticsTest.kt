package dk.nextstep.runningcoach.trainingplan.viewathletestatistics

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans.workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.GarminCompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletion
import dk.nextstep.runningcoach.usermanagement.CreateUser
import dk.nextstep.runningcoach.usermanagement.CreateUserService
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.get

/**
 * Feature-011 "View athlete statistics": the scenarios for VIEW-01 "Statistics" and the rules in section 7. The
 * calculation is tested on small training plans with completions (Feature-004), and the web API on an athlete without
 * a training plan.
 */
class AthleteStatisticsTest : IntegrationTest() {

    @Autowired
    private lateinit var createUserService: CreateUserService

    // Scenario: Plan compliance
    @Test
    fun `Plan compliance - 6 of 8 workouts and 3 of 4 quality workouts up to and including today`() {
        // Given the training plan has 8 workouts up to and including today, not counting recovery runs
        val workouts = listOf(
            run(1, 0, WorkoutType.EASY), run(1, 1, WorkoutType.SPEED), run(1, 2, WorkoutType.EASY), run(1, 3, WorkoutType.THRESHOLD),
            run(1, 4, WorkoutType.RECOVERY), run(1, 5, WorkoutType.EASY), run(1, 6, WorkoutType.LONG_RUN),
            run(2, 0, WorkoutType.EASY), run(2, 1, WorkoutType.TEMPO), run(2, 3, WorkoutType.THRESHOLD),
        )
        // And 6 of them are completed, and 3 of the 4 quality workouts are completed (also the recovery run, which does not count)
        val completed = workouts.filter { (it.week to it.day) in setOf(1 to 0, 1 to 1, 1 to 3, 1 to 4, 1 to 5, 1 to 6, 2 to 0) }

        // When the athlete opens VIEW-01 "Statistics" on Tuesday of week 2 (Tuesday 10 November 2026)
        val stats = statistics(workouts, completed.associate { it.id to completion(it) }, LocalDate.of(2026, 11, 10))

        // Then Workouts shows 6 of 8 (75 %), and Quality workouts shows 3 of 4 (75 %)
        assertEquals(Ratio(6, 8), stats.compliance.workouts)
        assertEquals(75, stats.compliance.workouts.percent)
        assertEquals(Ratio(3, 4), stats.compliance.qualityWorkouts)
        assertEquals(2, stats.currentWeek)
        // Workouts after today (Thursday's threshold workout) are not counted.
        assertEquals(8, stats.compliance.workouts.planned)
    }

    // Scenario: Planned and run km per week
    @Test
    fun `Planned and run km per week - week 2 shows 32 km planned and 30_7 km run`() {
        // Given week 2 has a planned volume of 32 km
        val workouts = listOf(run(2, 0, WorkoutType.EASY, km = 10), run(2, 2, WorkoutType.EASY, km = 8), run(2, 6, WorkoutType.LONG_RUN, km = 14))
        val plan = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("km"), START, weeks = 3, workouts = workouts)
            .let { p -> p.copy(weeks = p.weeks.map { if (it.number == 2) it.copy(volume = BigDecimal(32)) else it }) }
        // And the completed workouts in week 2 have Completed activities of 10.2 km, 8.0 km and 12.5 km
        val completions = mapOf(
            workouts[0].id to completion(workouts[0], manual = CompletedActivity(3600, BigDecimal("10.2"))),
            workouts[1].id to completion(workouts[1], garmin = garmin(km = BigDecimal("8.0"), load = 60)),
            workouts[2].id to completion(workouts[2], manual = CompletedActivity(4800, BigDecimal("12.5"))),
        )

        // When the athlete opens VIEW-01 "Statistics" in week 3
        val stats = AthleteStatistics.of(plan, completions, LocalDate.of(2026, 11, 17))

        // Then week 2 shows 32 km planned and 30.7 km run
        val week2 = stats.weeks[1]
        assertEquals(0, BigDecimal(32).compareTo(week2.plannedKm))
        assertEquals(0, BigDecimal("30.7").compareTo(week2.runKm))
        assertEquals(0, stats.compliance.withoutDistance)
        // Week 3 is the current week, and there are no weeks after it with run km.
        assertEquals(0, BigDecimal.ZERO.compareTo(stats.weeks[2].runKm))
    }

    // Rule: "A completed workout without a distance counts with its planned distance, and the view says how many"
    @Test
    fun `A completed workout without a distance counts with its planned distance`() {
        val workouts = listOf(run(1, 0, WorkoutType.EASY, km = 9))

        val stats = statistics(workouts, mapOf(workouts[0].id to completion(workouts[0])), LocalDate.of(2026, 11, 3))

        assertEquals(1, stats.compliance.withoutDistance)
        assertEquals(0, BigDecimal(9).compareTo(stats.weeks[0].runKm))
        assertNull(stats.weeks[1].runKm)
    }

    // Scenario: Estimated training load without Garmin
    @Test
    fun `Estimated training load without Garmin - a Tempo workout of 40 minutes counts with 100`() {
        // Given a Tempo workout is completed without a Garmin activity with the Duration 40 minutes
        val workouts = listOf(run(1, 1, WorkoutType.TEMPO, km = 8), run(1, 3, WorkoutType.EASY, km = 6))
        val completions = mapOf(
            workouts[0].id to completion(workouts[0], manual = CompletedActivity(40 * 60, BigDecimal(8))),
            workouts[1].id to completion(workouts[1], garmin = garmin(km = BigDecimal(6), load = 55)),
        )

        // When the athlete opens VIEW-01 "Statistics"
        val stats = statistics(workouts, completions, LocalDate.of(2026, 11, 5))

        // Then the workout counts with an estimated training load of 100 in its week, shown apart from Garmin's
        assertEquals(100, stats.weeks[0].estimatedLoad)
        assertEquals(55, stats.weeks[0].garminLoad)
        assertEquals(1, stats.trainingLoad.estimatedWorkouts)
    }

    // Rule: without an entered Duration the planned total time is used.
    @Test
    fun `A workout completed without details is estimated from its planned total time`() {
        val workouts = listOf(run(1, 0, WorkoutType.EASY, km = 6))

        val stats = statistics(workouts, mapOf(workouts[0].id to completion(workouts[0])), LocalDate.of(2026, 11, 2))

        // 30 minutes × 1.5
        assertEquals(45, stats.weeks[0].estimatedLoad)
    }

    // Scenario: Early signs of overload
    @Test
    fun `Early signs of overload - 420 in the last 7 days against 1200 in the last 28 days gives a warning`() {
        // Given the training plan has run for at least 28 days
        // And the training load of the last 7 days is 420, and of the last 28 days 1200 (Garmin load on Mondays and Thursdays)
        val loads = mapOf(1 to 100, 2 to 130, 3 to 130, 4 to 130, 5 to 210)
        val workouts = loads.keys.flatMap { listOf(run(it, 0, WorkoutType.EASY), run(it, 3, WorkoutType.EASY)) }
        val completions = workouts.associate { it.id to completion(it, garmin = garmin(load = loads.getValue(it.week))) }

        // When the athlete opens VIEW-01 "Statistics" on Sunday of week 5 (6 December 2026)
        val stats = statistics(workouts, completions, LocalDate.of(2026, 12, 6), weeks = 6)

        // Then a warning about early signs of overload is shown
        assertEquals(420, stats.trainingLoad.last7Days)
        assertEquals(300, stats.trainingLoad.average28Days)
        assertTrue(stats.trainingLoad.warning)
    }

    // Rule: "The warning is only shown when the training plan has run for at least 28 days"
    @Test
    fun `No warning before the training plan has run for 28 days`() {
        val workouts = listOf(run(1, 0, WorkoutType.EASY), run(2, 0, WorkoutType.EASY))
        val completions = mapOf(
            workouts[0].id to completion(workouts[0], garmin = garmin(load = 50)),
            workouts[1].id to completion(workouts[1], garmin = garmin(load = 400)),
        )

        val stats = statistics(workouts, completions, LocalDate.of(2026, 11, 9))

        assertFalse(stats.trainingLoad.warning)
    }

    // Scenario: Statistics without a training plan
    @Test
    fun `Statistics without a training plan - GET statistics answers 204`() {
        // Given the athlete has no training plan
        val username = "stats-${UUID.randomUUID().toString().take(8)}@example.com"
        createUserService.createUser(CreateUser(username, "a password 123", "Stats Runner", "Other", "1980-01-01"))

        // When the athlete opens VIEW-01 "Statistics", then there are no statistics (the view says so)
        mockMvc.get("/api/statistics?date=2026-11-09") { with(user(username)) }.andExpect { status { isNoContent() } }
    }

    private fun statistics(workouts: List<Workout>, completions: Map<String, WorkoutCompletion>, today: LocalDate, weeks: Int = 2) =
        AthleteStatistics.of(TestTrainingPlans.plan(TestTrainingPlans.uniqueId("stats"), START, weeks, workouts), completions, today)

    private fun run(week: Int, day: Int, type: WorkoutType, km: Int = 5) =
        workout(week, day, type).copy(distance = BigDecimal(km))

    private fun completion(workout: Workout, manual: CompletedActivity? = null, garmin: GarminCompletedActivity? = null) =
        WorkoutCompletion(workout.id, 1L, completed = true, completedActivity = manual, garminActivity = garmin)

    private fun garmin(km: BigDecimal? = null, load: Int? = null) = GarminCompletedActivity(
        garminActivityId = 1L, name = null, activityType = "running", start = null, workoutName = null, distance = km,
        duration = null, movingTime = null, averagePace = null, averageHr = null, maxHr = null, cadence = null,
        trainingLoad = load?.let(::BigDecimal), aerobicEffect = null, anaerobicEffect = null, effort = null, feel = null,
        compliance = null, ltHr = null, ltPace = null, intervals = emptyList(),
    )

    private companion object {
        /** Monday 2 November 2026. */
        val START: LocalDate = LocalDate.of(2026, 11, 2)
    }
}
