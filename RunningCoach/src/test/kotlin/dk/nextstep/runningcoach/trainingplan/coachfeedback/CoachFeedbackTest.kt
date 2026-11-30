package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentRequiredException
import dk.nextstep.runningcoach.FakeFeedbackAi
import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.CoachFeedbackSettingsStore
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.CoachFeedbackSet
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.CoachFeedbackSettingsService
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.InvalidCoachFeedbackException
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.SetCoachFeedback
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepTarget
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivityRecorded
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedInterval
import dk.nextstep.runningcoach.trainingplan.completeworkout.GarminCompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.TrainingPlanViews
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletedWithGarminActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletion
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import dk.nextstep.runningcoach.usermanagement.CreateUser
import dk.nextstep.runningcoach.usermanagement.CreateUserService
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * Feature-012 "Coach feedback on completed workout": the scenarios and rules, with the assessment by
 * TrainingParadigme/Feedback-rules.md, and Feature-008 CMD-04 "Set coach feedback". Each test has its own athlete (a
 * created user with LT HR 165 and LT pace 4:30) and its own training plan. EXT-01 "Claude" is [FakeFeedbackAi].
 */
@RecordApplicationEvents
class CoachFeedbackTest : IntegrationTest() {

    @Autowired private lateinit var coach: CoachService
    @Autowired private lateinit var eventStore: EventStore
    @Autowired private lateinit var trainingPlans: TrainingPlans
    @Autowired private lateinit var completeWorkoutService: CompleteWorkoutService
    @Autowired private lateinit var createUserService: CreateUserService
    @Autowired private lateinit var athletes: Athletes
    @Autowired private lateinit var profileService: ManageRunningProfileService
    @Autowired private lateinit var settings: CoachFeedbackSettingsService
    @Autowired private lateinit var settingsStore: CoachFeedbackSettingsStore
    @Autowired private lateinit var views: TrainingPlanViews
    @Autowired private lateinit var applicationEvents: ApplicationEvents

    // Scenario: Feedback on a threshold workout run as planned
    @Test
    fun `Feedback on a threshold workout run as planned - SVC-01 records EVT-03 As planned and EVT-05 from templates`() {
        val (plan, workout) = thresholdPlan(createdAthlete())
        // Given EVT-01 "Workout completed with Garmin activity" with 5 active intervals, average pace 4:31, average HR 162 and max HR 168
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        // When SVC-01 "Coach" reacts
        val feedback = coach.giveFeedback(plan.id, workout.id)

        // Then CMD-01 is performed and EVT-03 "Workout assessed" is recorded with the verdict "As planned"
        // Both are recorded in Coach's own stream for the workout; the workout's stream belongs to the Athlete app.
        assertEquals(listOf(WorkoutCompletedWithGarminActivity.TYPE), eventStore.readStream(WorkoutCompletion.streamId(workout.id)).map { it.type })
        val types = eventStore.readStream(WorkoutCompletion.coachFeedbackStreamId(workout.id)).map { it.type }
        assertEquals(listOf(WorkoutAssessed.TYPE, CoachFeedbackWritten.TYPE), types)
        assertEquals(1L, feedback.completionVersion)
        assertEquals(Verdict.AS_PLANNED, feedback.verdict)
        assertEquals(FeedbackModel.TEMPLATES, feedback.feedbackModel)
        assertEquals(DataBasis.GARMIN_SUMMARY, feedback.dataBasis)
        assertEquals(FEEDBACK_RULES, feedback.feedbackRules)
        assertTrue("each repetition" in feedback.notAssessed)
        assertTrue(feedback.wentWell.isNotEmpty())
    }

    // Scenario: A threshold workout run too hard
    @Test
    fun `A threshold workout run too hard - pace 8 s per km faster than the target and max HR 11 bpm above LT HR`() {
        val (plan, workout) = thresholdPlan(createdAthlete())
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 262, hr = 164, max = 176))

        coach.giveFeedback(plan.id, workout.id)

        val assessed = assessed(workout)
        assertEquals(Verdict.TOO_HARD, assessed.verdict)
        assertEquals(Assessment.TOO_HARD, assessed.findings.single { it.rule == "F-21" }.assessment)
        assertTrue(assessed.findings.single { it.rule == "F-21" }.text.contains("8 s/km faster"))
        assertTrue(assessed.findings.single { it.rule == "F-23" }.text.contains("11 bpm above LT HR"))
    }

    // Scenario: An incomplete workout
    @Test
    fun `An incomplete workout - 3 of 5 active intervals gives Incomplete`() {
        val (plan, workout) = thresholdPlan(createdAthlete())
        completeWithGarmin(plan, workout, garmin(count = 3, pace = 271, hr = 162, max = 168))

        coach.giveFeedback(plan.id, workout.id)

        assertEquals(Verdict.INCOMPLETE, assessed(workout).verdict)
    }

    // Scenario: Feedback with AI
    @Test
    fun `Feedback with AI - CMD-02 is performed and EVT-04 is recorded with the feedback model AI, the prompt and the ACL version`() {
        val athlete = createdAthlete()
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        val feedback = coach.giveFeedback(plan.id, workout.id)

        assertEquals(FeedbackModel.AI, feedback.feedbackModel)
        assertEquals("fake-chatgpt", feedback.aiModel)
        assertEquals("AI: As planned", feedback.headline)
        assertEquals("fake-prompt", feedback.promptVersion)
        assertEquals(AiCoachAcl.ACL_VERSION, feedback.aclVersion)
        assertNull(feedback.reason)
    }

    // Scenario: Personal data is never sent to the AI (F-70 – F-74)
    @Test
    fun `Personal data is never sent to the AI - only the age group`() {
        val athlete = createdAthlete()
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        coach.giveFeedback(plan.id, workout.id)

        val input = checkNotNull(FakeFeedbackAi.lastInput)
        assertTrue("\"ageGroup\":\"45-49\"" in input, input)
        listOf(athlete.username, "Coach Runner", "1978-03-23", "Threshold\"", workout.id).forEach { assertFalse(it in input, "$it was sent") }
    }

    // Scenario: The anti-corruption layer rejects an invented number
    @Test
    fun `The anti-corruption layer rejects an invented number - the feedback is written from templates`() {
        val athlete = createdAthlete()
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        FakeFeedbackAi.next = FakeFeedbackAi.Next.INVENTED_NUMBER
        val invented = coach.giveFeedback(plan.id, workout.id)
        FakeFeedbackAi.next = FakeFeedbackAi.Next.DIAGNOSIS
        val diagnosis = coach.giveFeedback(plan.id, workout.id)

        assertEquals(FeedbackModel.TEMPLATES, invented.feedbackModel)
        assertEquals("the AI answer was not valid", invented.reason)
        assertEquals("the AI answer was not valid", diagnosis.reason)
    }

    // Scenario: The AI limit is reached (FP-40)
    @Test
    fun `The AI limit is reached - the fourth feedback on a workout is written from templates`() {
        val athlete = createdAthlete()
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        repeat(3) { assertEquals(FeedbackModel.AI, coach.giveFeedback(plan.id, workout.id).feedbackModel) }
        val fourth = coach.giveFeedback(plan.id, workout.id)

        assertEquals(FeedbackModel.TEMPLATES, fourth.feedbackModel)
        assertEquals("AI limit reached", fourth.reason)
    }

    // Scenario: NextStep's AI key is rejected
    @Test
    fun `NextStep's AI key is rejected - the feedback is written from templates and says why`() {
        val athlete = createdAthlete()
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        FakeFeedbackAi.next = FakeFeedbackAi.Next.KEY_REJECTED
        val feedback = coach.giveFeedback(plan.id, workout.id)

        assertEquals(FeedbackModel.TEMPLATES, feedback.feedbackModel)
        assertEquals("NextStep's AI key was rejected", feedback.reason)
        assertNull(feedback.aiModel)
    }

    // Feature-016: without consent to health data the workout is not assessed
    @Test
    fun `Without consent to health data the workout is not assessed`() {
        val username = "nohealth-${UUID.randomUUID().toString().take(8)}@example.com"
        createUserService.createUser(CreateUser(username, "a password 123", "Paused Runner", "Other", "1978-03-23"))
        val athlete = checkNotNull(athletes.find(username))
        val (plan, workout) = thresholdPlan(athlete)
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        assertFailsWith<HealthDataConsentRequiredException> { coach.giveFeedback(plan.id, workout.id) }
        assertTrue(eventStore.readStream(WorkoutCompletion.coachFeedbackStreamId(workout.id)).isEmpty())
    }

    // Scenario: Feedback on a manual completion
    @Test
    fun `Feedback on a manual completion - the data basis is Entered by the athlete, and HR is not assessed`() {
        val athlete = createdAthlete()
        val easy = TestTrainingPlans.workout(1, 0, WorkoutType.EASY, totalTime = 45).copy(distance = BigDecimal(8))
        val plan = record(TestTrainingPlans.plan(TestTrainingPlans.uniqueId("coach"), START, 1, listOf(easy)), athlete)
        completeWorkoutService.markWorkoutCompleted(plan.id, easy.id)
        completeWorkoutService.setCompletedActivityDetails(plan.id, easy.id, CompletedActivity(45 * 60L, BigDecimal("8.0"), effort = 3, feel = 75))

        val feedback = coach.giveFeedback(plan.id, easy.id)

        assertEquals(DataBasis.ENTERED, feedback.dataBasis)
        assertTrue("HR" in feedback.notAssessed)
        assertEquals(Assessment.GOOD, assessed(easy).findings.single { it.rule == "F-50" }.assessment)
        // The completion published the stimulus that SVC-01 reacts to in the background (EVT-02).
        assertEquals(1, applicationEvents.stream(CompletedActivityRecorded::class.java).filter { it.workout == easy.id }.count())
    }

    // Scenario: The athlete asks for feedback; rule: all feedback is kept, and it follows the completion when it is undone.
    @Test
    fun `The athlete asks for feedback - all feedback is kept, the latest is shown, and undo hides it`() {
        val (plan, workout) = thresholdPlan(createdAthlete())
        completeWithGarmin(plan, workout, garmin(count = 5, pace = 271, hr = 162, max = 168))

        mockMvc.post("/api/coach/feedback/${plan.id}/${workout.id}") { with(athlete()); with(csrfToken()) }
            .andExpect { status { isOk() }; jsonPath("$.verdict") { value("AS_PLANNED") }; jsonPath("$.feedbackModel") { value("TEMPLATES") } }
        coach.giveFeedback(plan.id, workout.id)

        val written = eventStore.readStream(WorkoutCompletion.coachFeedbackStreamId(workout.id)).count { it.type == CoachFeedbackWritten.TYPE }
        assertEquals(2, written)
        assertEquals(Verdict.AS_PLANNED, viewed(plan, workout)?.verdict)
        completeWorkoutService.undoWorkoutCompletion(plan.id, workout.id)
        assertNull(viewed(plan, workout))
        assertFailsWith<RuntimeException> { coach.giveFeedback(plan.id, workout.id) }
        // Completed again: the feedback on the earlier completion is not shown until the coach has given new feedback.
        completeWorkoutService.markWorkoutCompleted(plan.id, workout.id)
        assertNull(viewed(plan, workout))
        coach.giveFeedback(plan.id, workout.id)
        assertEquals(3L, viewed(plan, workout)?.completionVersion)
    }

    // Feature-015, Scenario: The athlete consents to coach feedback with AI; Scenario: The athlete withdraws the consent
    @Test
    fun `The athlete consents to and withdraws AI feedback - CMD-01 records EVT-01 only when the choice changes`() {
        val athlete = createdAthlete()
        assertFailsWith<InvalidCoachFeedbackException> { settings.setCoachFeedback(athlete.username, SetCoachFeedback()) }

        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = true))
        settings.setCoachFeedback(athlete.username, SetCoachFeedback(aiFeedback = false))

        val events = eventStore.readStream(CoachFeedbackSettingsStore.streamId(athlete.username))
        assertEquals(listOf(CoachFeedbackSet.TYPE, CoachFeedbackSet.TYPE), events.map { it.type })
        assertFalse(settingsStore.load(athlete.username).settings.aiFeedback)
    }

    // Feature-015, Scenario: The user consents when the user is created
    @Test
    fun `The user consents to AI feedback when the user is created - SVC-01 Consent at sign-up performs CMD-01`() {
        val username = "signup-${UUID.randomUUID().toString().take(8)}@example.com"
        createUserService.createUser(CreateUser(username, "a password 123", "Sign Up", "Other", "1990-01-01", healthDataConsent = "yes", aiCoachFeedback = "yes"))

        assertTrue(settings.aiFeedback(username))
        assertEquals(listOf(CoachFeedbackSet.TYPE), eventStore.readStream(CoachFeedbackSettingsStore.streamId(username)).map { it.type })
    }

    // Feature-015 VIEW-01 "Coach feedback settings" and CMD-01 in the Coach app's API
    @Test
    fun `The athlete sets coach feedback in the Coach app - the view shows the choice but never the key`() {
        mockMvc.get("/api/coach/settings") { with(athlete()) }
            .andExpect { status { isOk() }; jsonPath("$.aiFeedback") { value(false) } }
        mockMvc.post("/api/coach/settings") {
            with(athlete()); with(csrfToken())
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isBadRequest() }; jsonPath("$.detail") { value("Choose coach feedback with or without AI.") } }
    }

    private fun createdAthlete(): Athlete {
        val username = "coach-${UUID.randomUUID().toString().take(8)}@example.com"
        createUserService.createUser(CreateUser(username, "a password 123", "Coach Runner", "Other", "1978-03-23", healthDataConsent = "yes"))
        val athlete = checkNotNull(athletes.find(username))
        profileService.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(165), BigDecimal(270), BigDecimal(185)))
        return athlete
    }

    /** A threshold workout on Tuesday of week 1: warm-up, 5 × 5:00 at 4:30 with 1:00 jog, cool-down. */
    private fun thresholdPlan(athlete: Athlete): Pair<TrainingPlan, Workout> {
        val workout = TestTrainingPlans.workout(
            1, 1, WorkoutType.THRESHOLD, totalTime = 55,
            steps = listOf(
                Step(1, StepKind.WARM_UP, "15:00", target = StepTarget.HR, pace = "6:00", hr = "<140"),
                Step(2, repeat = 5, steps = listOf(
                    Step(kind = StepKind.RUN, duration = "5:00", target = StepTarget.PACE, pace = "4:30", hr = "155–165"),
                    Step(kind = StepKind.RECOVERY, duration = "1:00", target = StepTarget.HR, pace = "6:30", hr = "<130"),
                )),
                Step(3, StepKind.COOL_DOWN, "10:00", target = StepTarget.HR, pace = "6:30", hr = "<130"),
            ),
        )
        return record(TestTrainingPlans.plan(TestTrainingPlans.uniqueId("coach"), START, 1, listOf(workout)), athlete) to workout
    }

    private fun record(plan: TrainingPlan, athlete: Athlete): TrainingPlan {
        trainingPlans.record(plan, 0L, athlete)
        return plan
    }

    /** EVT-04 "Workout completed with Garmin activity" as CMD-03 records it (the fake Garmin is not needed here). */
    private fun completeWithGarmin(plan: TrainingPlan, workout: Workout, activity: GarminCompletedActivity) {
        eventStore.append(
            WorkoutCompletion.streamId(workout.id), 0L,
            listOf(NewEvent(WorkoutCompletedWithGarminActivity.TYPE, WorkoutCompletedWithGarminActivity(plan.id, workout.id, activity))),
        )
    }

    private fun garmin(count: Int, pace: Int, hr: Int, max: Int) = GarminCompletedActivity(
        garminActivityId = Math.abs(UUID.randomUUID().mostSignificantBits), name = "Threshold", activityType = "running",
        start = START.plusDays(1).atTime(7, 0), workoutName = null, distance = BigDecimal("11.0"), duration = 55 * 60L,
        movingTime = 55 * 60L, averagePace = 300, averageHr = 150, maxHr = max, cadence = 176, trainingLoad = BigDecimal(120),
        aerobicEffect = BigDecimal("3.5"), anaerobicEffect = BigDecimal("0.8"), effort = 7, feel = 50, compliance = 92,
        ltHr = 165, ltPace = 270,
        intervals = listOf(
            CompletedInterval(StepKind.WARM_UP, 1, BigDecimal("2.5"), 900, 360, 130, 140),
            CompletedInterval(StepKind.RUN, count, BigDecimal(count * 1.1), count * 300L, pace, hr, max),
            CompletedInterval(StepKind.RECOVERY, count, BigDecimal("0.8"), count * 60L, 390, 128, 140),
            CompletedInterval(StepKind.COOL_DOWN, 1, BigDecimal("1.5"), 600, 390, 125, 135),
        ),
    )

    private fun assessed(workout: Workout): WorkoutAssessed =
        eventStore.readStream(WorkoutCompletion.coachFeedbackStreamId(workout.id)).last { it.type == WorkoutAssessed.TYPE }
            .let { jsonMapper.readValue(it.data, WorkoutAssessed::class.java) }

    private fun viewed(plan: TrainingPlan, workout: Workout): CoachFeedbackWritten? =
        checkNotNull(views.find(plan.id, START.plusDays(1))).weeks[0].days[1].workout?.coachFeedback

    @Autowired private lateinit var jsonMapper: tools.jackson.databind.json.JsonMapper

    private companion object {
        val START: LocalDate = LocalDate.of(2026, 11, 2)
    }
}
