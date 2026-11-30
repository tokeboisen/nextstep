package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.CoachFeedbackSettingsService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletions
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletedManually
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletedWithActivityFile
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedSteps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import java.time.LocalDate
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletedWithGarminActivity
import dk.nextstep.runningcoach.eventstore.EventsAppended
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
 * feedback with AI" (EXT-01 "ChatGPT", through the anti-corruption layer [AiCoachAcl]) or CMD-03 "Write feedback from
 * templates" → EVT-04/EVT-05 "Coach feedback written". Both events are kept in Coach's own stream for the workout,
 * `coach-feedback:<workout-ID>`, with the version of the completion they assess (Feature-012 version 9).
 */
@Service
@Profile(Apps.COACH)
class CoachService(
    private val eventStore: EventStore,
    private val trainingPlans: TrainingPlans,
    private val athletes: Athletes,
    private val profiles: AthleteRunningProfiles,
    private val workoutCompletions: WorkoutCompletions,
    private val settings: CoachFeedbackSettingsService,
    private val ai: FeedbackAi,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {
    private val acl = AiCoachAcl(jsonMapper)

    /** CMD-01 and the writing for a completed [workout] in [trainingPlan]; returns the recorded feedback. */
    fun giveFeedback(trainingPlan: String, workout: String): CoachFeedbackWritten {
        val stored = trainingPlans.latest(trainingPlan) ?: throw TrainingPlanNotFoundException(trainingPlan)
        val plan = stored.trainingPlan
        val planned = plan.workout(workout) ?: throw WorkoutNotFoundException(trainingPlan, workout)
        val completions = workoutCompletions.completions(plan.workouts.map { it.id })
        val completion = completions[workout]?.takeIf { it.completed } ?: throw WorkoutNotCompletedException(workout)
        val owner = stored.athlete?.let(athletes::find)
        // Without consent to health data the workout is not assessed (Feature-016).
        owner?.let(consents::require)
        val zones = owner?.let { profiles.load(it).zones }
        val date = plan.dateOf(planned.week, planned.day)
        val earlier = plan.workouts.filter { it.id != workout && plan.dateOf(it.week, it.day) < date }.sortedByDescending { plan.dateOf(it.week, it.day) }
        // F-55: the same definition and variant run earlier, from Garmin or a file.
        val previous = earlier.filter { it.definition == planned.definition && it.variant == planned.variant }
            .firstNotNullOfOrNull { completions[it.id]?.takeIf { c -> c.completed }?.let { c -> c.garminActivity ?: c.fileActivity?.summary() } }
        // F-91: the earlier easy runs and long runs from activity files, newest first.
        val baseline = earlier.filter { it.type == WorkoutType.EASY || it.type == WorkoutType.LONG_RUN }
            .mapNotNull { completions[it.id]?.takeIf { c -> c.completed }?.fileActivity }
        val load = AthleteStatistics.of(plan, completions, date).trainingLoad

        val assessment = WorkoutAssessor.assess(
            AssessmentInput(planned, completion.garminActivity, completion.completedActivity, zones, load.warning, previous, completion.fileActivity, baseline),
        )
        val assessed = WorkoutAssessed(
            trainingPlan, workout, assessment.verdict, assessment.findings, assessment.notAssessed, assessment.dataBasis, FEEDBACK_RULES,
            assessment.measurements, assessment.quality,
        )
        append(workout, WorkoutAssessed.TYPE, assessed)

        // SVC-02: with AI when the athlete has consented and is within the limits (F-64, F-67), otherwise from templates.
        val feedbackStreams = eventStore.readStreams(plan.workouts.map { WorkoutCompletion.coachFeedbackStreamId(it.id) })
        val written = feedbackStreams.flatMap { (_, events) -> events.filter { it.type == CoachFeedbackWritten.TYPE } }
            .map { jsonMapper.readValue(it.data, CoachFeedbackWritten::class.java) }
        val today = LocalDate.now(clock)
        val consented = owner?.let { settings.aiFeedback(it.username) } ?: false
        var reason: String? = when {
            !consented -> null
            written.count { it.workout == workout && it.feedbackModel == FeedbackModel.AI } >= FP_40_AI_PER_WORKOUT -> "AI limit reached"
            written.count { it.feedbackModel == FeedbackModel.AI && it.writtenAt.atZone(clock.zone).toLocalDate() == today } >= FP_41_AI_PER_DAY -> "AI limit reached"
            else -> null
        }
        val steps = PlannedSteps.flatten(planned)
        val text: CoachText? = if (consented && reason == null) {
            val context = CoachContext(
                workout = planned,
                steps = steps,
                plan = plan,
                date = date,
                birthdate = owner?.birthdate,
                zones = zones,
                file = completion.fileActivity,
                garmin = completion.garminActivity,
                entered = completion.completedActivity,
                assessment = assessed,
                history = earlier.filter { it.type == planned.type }.mapNotNull { w -> completions[w.id]?.takeIf { it.completed }?.let { history(plan, w, it) } },
                previousHeadlines = written.filter { it.workout != workout }.sortedByDescending { it.writtenAt }.map { it.headline ?: it.summary }.take(2),
                load = load,
            )
            try {
                val input = acl.input(context)
                acl.read(ai.write(jsonMapper.writeValueAsString(input), acl.schema()), input, context)
            } catch (e: AiFeedbackException) {
                reason = e.reason
                if (e.reason == "the AI answer was not valid") log.warn("The AI answer for workout {} was not valid: {}", workout, AiCoachAcl.lastInvalidReason)
                null
            }
        } else {
            null
        }
        val feedback = text ?: FeedbackTemplates.write(planned, assessed)
        val event = CoachFeedbackWritten(
            trainingPlan = trainingPlan,
            workout = workout,
            summary = feedback.summary,
            wentWell = feedback.wentWell,
            adjust = feedback.adjust,
            nextWorkouts = feedback.nextWorkouts,
            verdict = feedback.verdict,
            dataBasis = assessed.dataBasis,
            notAssessed = feedback.notAssessed,
            feedbackModel = if (text != null) FeedbackModel.AI else FeedbackModel.TEMPLATES,
            aiModel = if (text != null) ai.model else null,
            reason = reason,
            feedbackRules = FEEDBACK_RULES,
            writtenAt = Instant.now(clock),
            completionVersion = completion.completedVersion,
            headline = feedback.headline,
            verdictReason = feedback.verdictReason,
            quality = feedback.quality,
            runningForm = feedback.runningForm,
            recovery = feedback.recovery,
            evidence = feedback.evidence,
            promptVersion = if (text != null) ai.promptVersion else null,
            schemaVersion = if (text != null) AiCoachAcl.SCHEMA_VERSION else null,
            aclVersion = if (text != null) AiCoachAcl.ACL_VERSION else null,
        )
        append(workout, CoachFeedbackWritten.TYPE, event)
        return event
    }

    /** An earlier workout's key figures for the context (F-66). */
    private fun history(plan: TrainingPlan, w: Workout, c: WorkoutCompletion): HistoryWorkout {
        val summary = c.fileActivity?.summary() ?: c.garminActivity
        val active = summary?.intervals?.filter { it.kind == StepKind.RUN }.orEmpty()
        return HistoryWorkout(
            date = plan.dateOf(w.week, w.day),
            type = w.type,
            definition = w.definition,
            durationSec = summary?.duration ?: c.completedActivity?.duration,
            distanceM = (summary?.distance ?: c.completedActivity?.distance)?.multiply(java.math.BigDecimal(1000))?.toInt(),
            avgPaceSecPerKm = active.firstOrNull()?.averagePace ?: summary?.averagePace,
            avgHr = active.firstOrNull()?.averageHr ?: summary?.averageHr,
            effort = summary?.effort ?: c.completedActivity?.effort,
        )
    }

    private companion object {
        /** FP-40 and FP-41 (Feedback-rules.md): AI feedbacks per workout and per day, per athlete. */
        const val FP_40_AI_PER_WORKOUT = 3
        const val FP_41_AI_PER_DAY = 10
        val log = LoggerFactory.getLogger(CoachService::class.java)
    }

    /** Appends to Coach's feedback stream for the workout; another append in between is retried once. */
    private fun append(workout: String, type: String, event: Any) {
        val stream = WorkoutCompletion.coachFeedbackStreamId(workout)
        repeat(2) { attempt ->
            val version = eventStore.readStream(stream).lastOrNull()?.version ?: 0L
            try {
                eventStore.append(stream, version, listOf(NewEvent(type, event)))
                return
            } catch (e: WrongExpectedVersionException) {
                if (attempt == 1) throw e
            }
        }
    }
}

/**
 * The stimuli EVT-01, EVT-02 and EVT-06 (Feature-004 EVT-04, EVT-05 and EVT-06): SVC-01 reacts in the background to a completed activity
 * from the Athlete app – in the same process or as a copy from the event river – so completing a workout does not wait
 * for the AI. Can be switched off with `runningcoach.coach-feedback.automatic=false` (the tests do).
 */
@Component
@Profile(Apps.COACH)
class CoachTrigger(
    private val coach: CoachService,
    private val jsonMapper: JsonMapper,
    @Value("\${runningcoach.coach-feedback.automatic:true}") private val automatic: Boolean,
) {
    private val executor = Executors.newSingleThreadExecutor()

    @EventListener
    fun onEventsAppended(appended: EventsAppended) {
        if (!automatic || appended.category != "workout") return
        appended.events.filter { it.type in COMPLETED_ACTIVITY }.forEach { event ->
            val data = jsonMapper.readTree(event.data)
            val trainingPlan = data.path("trainingPlan").asString()
            val workout = data.path("workout").asString()
            executor.execute {
                try {
                    coach.giveFeedback(trainingPlan, workout)
                } catch (e: RuntimeException) {
                    log.warn("Coach feedback for workout {} failed: {}", workout, e.message)
                }
            }
        }
    }

    private companion object {
        val COMPLETED_ACTIVITY = setOf(WorkoutCompletedWithGarminActivity.TYPE, WorkoutCompletedManually.TYPE, WorkoutCompletedWithActivityFile.TYPE)
        val log = LoggerFactory.getLogger(CoachTrigger::class.java)
    }
}

/** VIEW-01 "Coach feedback": the athlete asks for feedback on a completed workout (CMD-01). */
@RestController
@Profile(Apps.COACH)
class CoachFeedbackController(private val coach: CoachService) {

    @PostMapping("/api/coach/feedback/{trainingPlan}/{workout}")
    @ResponseStatus(HttpStatus.OK)
    fun giveFeedback(@PathVariable trainingPlan: String, @PathVariable workout: String): CoachFeedbackWritten =
        coach.giveFeedback(trainingPlan, workout)
}
