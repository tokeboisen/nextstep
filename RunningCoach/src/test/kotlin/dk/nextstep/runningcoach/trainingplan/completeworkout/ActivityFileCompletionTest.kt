package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentRequiredException
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepTarget
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.coachfeedback.CoachService
import dk.nextstep.runningcoach.trainingplan.coachfeedback.DataBasis
import dk.nextstep.runningcoach.trainingplan.coachfeedback.RepetitionAssessment
import dk.nextstep.runningcoach.trainingplan.coachfeedback.StimulusAchieved
import dk.nextstep.runningcoach.trainingplan.coachfeedback.Verdict
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.InvalidActivityFileException
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.Second
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.SyntheticRuns
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.multipart

/** Feature-004 CMD-05 "Complete with activity file" and the coach's assessment of its periods (Feature-012, F-80 – F-88). */
class ActivityFileCompletionTest : IntegrationTest() {

    @Autowired private lateinit var service: CompleteWorkoutService
    @Autowired private lateinit var trainingPlans: TrainingPlans
    @Autowired private lateinit var eventStore: EventStore
    @Autowired private lateinit var coach: CoachService
    @Autowired private lateinit var profiles: ManageRunningProfileService
    @Autowired private lateinit var consents: HealthDataConsentService

    // Scenario: The athlete completes a workout with a FIT file
    @Test
    fun `The athlete completes a workout with a FIT file - EVT-06 with the periods matched to the planned steps`() {
        val (plan, workout) = thresholdPlan(runner())
        val file = SyntheticRuns.fit(threshold())

        mockMvc.multipart("/api/training-plans/${plan.id}/workouts/${workout.id}/complete-with-activity-file") {
            file(MockMultipartFile("file", "run.fit", "application/octet-stream", file))
            with(athlete()); with(csrfToken())
        }.andExpect { status { isNoContent() } }

        val events = eventStore.readStream(WorkoutCompletion.streamId(workout.id))
        assertEquals(listOf(WorkoutCompletedWithActivityFile.TYPE), events.map { it.type })
        // GPS positions are never stored (the synthetic file has them in every record).
        assertFalse(Regex(""""(?:position|lat|lon|latitude|longitude)\w*"\s*:""", RegexOption.IGNORE_CASE).containsMatchIn(events.single().data))
        val activity = assertNotNull(service.completion(workout.id).fileActivity)
        assertEquals("FIT", activity.fileType)
        assertEquals("DETECTED", activity.periodMatching)
        val runs = activity.periods.filter { it.kind == StepKind.RUN }
        assertEquals(listOf("S2.1", "S2.2", "S2.3", "S2.4", "S2.5"), runs.map { it.plannedStep })
        assertEquals(7, activity.effort)
        assertEquals(50, activity.feel)
        assertTrue(activity.samples.size > 100)
    }

    // Scenario: A file that is not a run is rejected
    @Test
    fun `A file that is not a run is rejected - nothing is recorded`() {
        val (plan, workout) = thresholdPlan(runner())
        val bike = SyntheticRuns.fit(SyntheticRuns.constant(600, 7.0, 130), sport = SyntheticRuns.SPORT_CYCLING)

        val e = assertFailsWith<InvalidActivityFileException> { service.completeWithActivityFile(plan.id, workout.id, bike, null, null) }

        assertEquals("Only a run can complete a workout.", e.message)
        assertTrue(eventStore.readStream(WorkoutCompletion.streamId(workout.id)).isEmpty())
    }

    // Scenario: An uploaded run cannot be chosen again
    @Test
    fun `An uploaded run cannot complete another workout`() {
        val athlete = runner()
        val (plan, workout) = thresholdPlan(athlete, extra = 1)
        val file = SyntheticRuns.fit(threshold())
        service.completeWithActivityFile(plan.id, workout.id, file, null, null)
        val other = plan.workouts.last()

        assertFailsWith<ActivityAlreadyChosenException> { service.completeWithActivityFile(plan.id, other.id, file, null, null) }
    }

    // Feature-016: a completion with a file is rejected while paused
    @Test
    fun `A completion with a file is rejected while the health features are paused`() {
        val athlete = Athlete("paused-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))
        consents.setConsent(athlete, false)
        val (plan, workout) = thresholdPlan(athlete)

        assertFailsWith<HealthDataConsentRequiredException> { service.completeWithActivityFile(plan.id, workout.id, SyntheticRuns.fit(threshold()), null, null) }
    }

    // Feature-012, Scenario: Feedback on a threshold workout run as planned
    @Test
    fun `The coach assesses each repetition from the file - stimulus achieved and every repetition on target`() {
        val athlete = runner()
        val (plan, workout) = thresholdPlan(athlete)
        service.completeWithActivityFile(plan.id, workout.id, SyntheticRuns.fit(threshold()), null, null)

        val feedback = coach.giveFeedback(plan.id, workout.id)

        assertEquals(DataBasis.ACTIVITY_FILE, feedback.dataBasis)
        val quality = assertNotNull(feedback.quality)
        assertEquals(StimulusAchieved.YES, quality.stimulusAchieved)
        assertEquals(List(5) { RepetitionAssessment.ON_TARGET }, quality.repetitions.map { it.assessment })
        assertEquals(Verdict.AS_PLANNED, feedback.verdict)
    }

    // Feature-012, Scenario: A threshold workout run too hard
    @Test
    fun `Two repetitions run too fast - F-80 finds them and the proposed verdict is Too hard`() {
        val athlete = runner()
        val (plan, workout) = thresholdPlan(athlete)
        service.completeWithActivityFile(plan.id, workout.id, SyntheticRuns.fit(threshold(fastReps = setOf(3, 4))), null, null)

        val feedback = coach.giveFeedback(plan.id, workout.id)

        assertEquals(Verdict.TOO_HARD, feedback.verdict)
        val reps = assertNotNull(feedback.quality).repetitions
        assertEquals(listOf("S2.3", "S2.4"), reps.filter { it.assessment == RepetitionAssessment.TOO_FAST }.map { it.stepRef })
    }

    private fun runner(): Athlete {
        val athlete = consented(Athlete("file-${UUID.randomUUID()}@example.com", "File Runner", "Male", LocalDate.of(1978, 3, 23)))
        profiles.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(165), BigDecimal(270), BigDecimal(185)))
        return athlete
    }

    /** Warm-up 15:00 at 6:00/km, 5 × 5:00 at 4:30/km with 1:00 recovery at 6:30/km, cool-down 10:00 at 6:30/km. */
    private fun threshold(fastReps: Set<Int> = emptySet()): List<Second> = buildList {
        addAll(SyntheticRuns.constant(900, 1000.0 / 360, 130))
        for (rep in 1..5) {
            addAll(SyntheticRuns.constant(300, 1000.0 / (if (rep in fastReps) 262 else 270), 162))
            if (rep < 5) addAll(SyntheticRuns.constant(60, 1000.0 / 390, 135))
        }
        addAll(SyntheticRuns.constant(600, 1000.0 / 390, 128))
    }

    private fun thresholdPlan(athlete: Athlete, extra: Int = 0): Pair<TrainingPlan, Workout> {
        val workout = TestTrainingPlans.workout(
            1, 1, WorkoutType.THRESHOLD, totalTime = 55,
            steps = listOf(
                Step(1, StepKind.WARM_UP, "15:00", target = StepTarget.HR, pace = "6:00", hr = "<140"),
                Step(2, repeat = 5, steps = listOf(
                    Step(kind = StepKind.RUN, duration = "5:00", target = StepTarget.PACE, pace = "4:30", hr = "155–165"),
                    Step(kind = StepKind.RECOVERY, duration = "1:00", target = StepTarget.HR, pace = "6:30", hr = "<140"),
                )),
                Step(3, StepKind.COOL_DOWN, "10:00", target = StepTarget.HR, pace = "6:30", hr = "<140"),
            ),
        )
        val others = (1..extra).map { TestTrainingPlans.workout(1, 2 + it, WorkoutType.EASY, totalTime = 40) }
        val plan = TestTrainingPlans.plan(TestTrainingPlans.uniqueId("file"), LocalDate.of(2026, 11, 9), 1, listOf(workout) + others)
        trainingPlans.record(plan, 0L, athlete)
        return plan to workout
    }
}
