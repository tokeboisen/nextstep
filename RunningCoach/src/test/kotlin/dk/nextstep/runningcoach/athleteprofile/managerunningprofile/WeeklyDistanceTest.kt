package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * Feature-002 SVC-02 "Weekly distance calculator" → CMD-05 "Calculate weekly distance" → EVT-06 "Weekly distance
 * calculated", from the completed workouts of the athlete's training plan.
 */
class WeeklyDistanceTest : IntegrationTest() {

    @Autowired private lateinit var calculator: WeeklyDistanceCalculator
    @Autowired private lateinit var trainingPlans: TrainingPlans
    @Autowired private lateinit var completeWorkoutService: CompleteWorkoutService
    @Autowired private lateinit var profiles: AthleteRunningProfiles
    @Autowired private lateinit var eventStore: EventStore

    @Test
    fun `The average of the latest complete weeks is needed from at least 2 weeks, in whole km`() {
        assertNull(WeeklyDistance.calculate(listOf(1 to BigDecimal(18))))
        assertEquals(BigDecimal(15), WeeklyDistance.calculate(listOf(1 to BigDecimal(18), 2 to BigDecimal(12))))
        // Only the latest 4 weeks count: (20 + 20 + 30 + 30) / 4 = 25.
        assertEquals(BigDecimal(25), WeeklyDistance.calculate(listOf(1 to BigDecimal(100), 2 to BigDecimal(20), 3 to BigDecimal(20), 4 to BigDecimal(30), 5 to BigDecimal(30))))
    }

    // Rule: the average run km of the latest complete weeks with completed workouts; recovery runs do not count, and a
    // completed workout without a distance counts with its planned distance.
    @Test
    fun `CMD-05 records EVT-06 with the average run km of the complete weeks, and only when the value changes`() {
        val athlete = consented(Athlete("weekly-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23)))
        val w1a = run(1, 0, WorkoutType.EASY, 10)
        val w1b = run(1, 3, WorkoutType.LONG_RUN, 8)
        val w1r = run(1, 4, WorkoutType.RECOVERY, 3)
        val w2a = run(2, 0, WorkoutType.EASY, 12)
        val w2b = run(2, 3, WorkoutType.EASY, 6)
        val plan = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("weekly"), NOVEMBER_2_2026, 4, listOf(w1a, w1b, w1r, w2a, w2b))
        trainingPlans.record(plan, 0L, athlete)
        manual(plan.id, w1a.id, "10.0")
        manual(plan.id, w1b.id, "8.0")
        manual(plan.id, w1r.id, "5.0") // a recovery run does not count
        manual(plan.id, w2a.id, "12.0")
        completeWorkoutService.markWorkoutCompleted(plan.id, w2b.id) // no distance: the planned 6 km count

        // Week 1: 18 km, week 2: 18 km; the week with today (week 4) is not complete.
        calculator.calculateWeeklyDistance(athlete, LocalDate.of(2026, 11, 25))
        calculator.calculateWeeklyDistance(athlete, LocalDate.of(2026, 11, 25))

        val profile = profiles.load(athlete)
        assertEquals(0, BigDecimal(18).compareTo(profile.weeklyDistance))
        assertEquals(WeeklyDistanceSource.CALCULATED, profile.weeklyDistanceSource)
        assertEquals(1, eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).count { it.type == WeeklyDistanceCalculated.TYPE })
    }

    private fun run(week: Int, day: Int, type: WorkoutType, km: Int) = TestTrainingPlans.workout(week, day, type).copy(distance = BigDecimal(km))

    private fun manual(plan: String, workout: String, km: String) {
        completeWorkoutService.markWorkoutCompleted(plan, workout)
        completeWorkoutService.setCompletedActivityDetails(plan, workout, CompletedActivity(3600, BigDecimal(km)))
    }

    private companion object {
        val NOVEMBER_2_2026: LocalDate = LocalDate.of(2026, 11, 2)
    }
}
