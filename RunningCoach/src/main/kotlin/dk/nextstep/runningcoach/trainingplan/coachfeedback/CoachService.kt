package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.manageappsettings.CoachFeedbackSettingsService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivityRecorded
import dk.nextstep.runningcoach.trainingplan.completeworkout.TrainingPlanNotFoundException
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletion
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutNotCompletedException
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutNotFoundException
import dk.nextstep.runningcoach.trainingplan.viewathletestatistics.AthleteStatistics
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.time.Clock
import java.time.Instant
import java.util.concurrent.Executors
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper

/**
 * SVC-01 "Coach" and SVC-02 "Feedback writer": CMD-01 "Assess workout" → EVT-03 "Workout assessed", then CMD-02 "Write
 * feedback with AI" (EXT-01 "Claude") or CMD-03 "Write feedback from templates" → EVT-04/EVT-05 "Coach feedback written".
 * Both events are recorded on the Completed activity in the workout's stream (Feature-012, version 3).
 */
@Service
class CoachService(
    private val eventStore: EventStore,
    private val trainingPlans: TrainingPlans,
    private val athletes: Athletes,
    private val profiles: AthleteRunningProfiles,
    private val completeWorkoutService: CompleteWorkoutService,
    private val settings: CoachFeedbackSettingsService,
    private val ai: FeedbackAi,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) {

    /** CMD-01 and the writing for a completed [workout] in [trainingPlan]; returns the recorded feedback. */
    fun giveFeedback(trainingPlan: String, workout: String): CoachFeedbackWritten {
        val stored = trainingPlans.latest(trainingPlan) ?: throw TrainingPlanNotFoundException(trainingPlan)
        val plan = stored.trainingPlan
        val planned = plan.workout(workout) ?: throw WorkoutNotFoundException(trainingPlan, workout)
        val completions = completeWorkoutService.completions(plan.workouts.map { it.id })
        val completion = completions[workout]?.takeIf { it.completed } ?: throw WorkoutNotCompletedException(workout)
        val owner = stored.athlete?.let(athletes::find)
        val zones = owner?.let { profiles.load(it).zones }
        val date = plan.dateOf(planned.week, planned.day)
        // The same definition and variant run earlier with a Garmin activity (F-55).
        val previous = plan.workouts
            .filter { it.id != workout && it.definition == planned.definition && it.variant == planned.variant && plan.dateOf(it.week, it.day) < date }
            .sortedByDescending { plan.dateOf(it.week, it.day) }
            .firstNotNullOfOrNull { completions[it.id]?.takeIf { c -> c.completed }?.garminActivity }
        val overload = AthleteStatistics.of(plan, completions, date).trainingLoad.warning

        val assessment = WorkoutAssessor.assess(
            AssessmentInput(planned, completion.garminActivity, completion.completedActivity, zones, overload, previous),
        )
        val assessed = WorkoutAssessed(
            trainingPlan, workout, assessment.verdict, assessment.findings, assessment.notAssessed, assessment.dataBasis, FEEDBACK_RULES,
        )
        append(workout, WorkoutAssessed.TYPE, assessed)

        // SVC-02: with AI when the athlete has chosen it and has a key, otherwise from templates (F-62 – F-64).
        val chosen = owner?.let { settings.settings(it).aiFeedback } ?: false
        val key = if (chosen) owner?.let(settings::aiApiKey) else null
        val zonesText = zones?.let { jsonMapper.writeValueAsString(mapOf("ltHr" to it.ltHr, "ltPace" to it.ltPace, "zones" to it.zones)) } ?: "unknown"
        var reason: String? = if (chosen && key == null) "the AI API key could not be read" else null
        val text = key?.let {
            try {
                ai.write(it, planned, assessed, zonesText)
            } catch (e: AiFeedbackException) {
                reason = e.reason
                null
            }
        }
        val feedback = text ?: FeedbackTemplates.write(planned, assessed)
        val written = CoachFeedbackWritten(
            trainingPlan = trainingPlan,
            workout = workout,
            summary = feedback.summary,
            wentWell = feedback.wentWell,
            adjust = feedback.adjust,
            nextWorkouts = feedback.nextWorkouts,
            verdict = assessed.verdict,
            dataBasis = assessed.dataBasis,
            notAssessed = assessed.notAssessed,
            feedbackModel = if (text != null) FeedbackModel.AI else FeedbackModel.TEMPLATES,
            aiModel = if (text != null) ai.model else null,
            reason = reason,
            feedbackRules = FEEDBACK_RULES,
            writtenAt = Instant.now(clock),
        )
        append(workout, CoachFeedbackWritten.TYPE, written)
        return written
    }

    /** Appends to the workout's stream on top of its current version; another append in between is retried once. */
    private fun append(workout: String, type: String, event: Any) {
        repeat(2) { attempt ->
            val version = eventStore.readStream(WorkoutCompletion.streamId(workout)).lastOrNull()?.version ?: 0L
            try {
                eventStore.append(WorkoutCompletion.streamId(workout), version, listOf(NewEvent(type, event)))
                return
            } catch (e: WrongExpectedVersionException) {
                if (attempt == 1) throw e
            }
        }
    }
}

/**
 * The stimuli EVT-01 and EVT-02 (Feature-004 EVT-04 and EVT-05): SVC-01 reacts in the background, so completing a workout
 * does not wait for the AI. Can be switched off with `runningcoach.coach-feedback.automatic=false` (the tests do).
 */
@Component
class CoachTrigger(
    private val coach: CoachService,
    @Value("\${runningcoach.coach-feedback.automatic:true}") private val automatic: Boolean,
) {
    private val executor = Executors.newSingleThreadExecutor()

    @EventListener
    fun onCompletedActivity(event: CompletedActivityRecorded) {
        if (!automatic) return
        executor.execute {
            try {
                coach.giveFeedback(event.trainingPlan, event.workout)
            } catch (e: RuntimeException) {
                log.warn("Coach feedback for workout {} failed: {}", event.workout, e.message)
            }
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CoachTrigger::class.java)
    }
}

/** VIEW-01 "Coach feedback": the athlete asks for feedback on a completed workout (CMD-01). */
@RestController
class CoachFeedbackController(private val coach: CoachService) {

    @PostMapping("/api/training-plans/{trainingPlan}/workouts/{workout}/coach-feedback")
    @ResponseStatus(HttpStatus.OK)
    fun giveFeedback(@PathVariable trainingPlan: String, @PathVariable workout: String): CoachFeedbackWritten =
        coach.giveFeedback(trainingPlan, workout)
}
