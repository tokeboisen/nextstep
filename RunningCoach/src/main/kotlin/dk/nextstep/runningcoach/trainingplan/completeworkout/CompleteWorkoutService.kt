package dk.nextstep.runningcoach.trainingplan.completeworkout

import kotlin.math.roundToInt
import java.time.temporal.ChronoUnit
import java.time.ZoneId
import java.time.LocalDateTime
import java.math.RoundingMode
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedSteps
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.PlannedStep
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.ParsedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.InvalidActivityFileException
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.ActivityPeriods
import dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile.ActivityFiles
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentRequiredException
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.manageappsettings.GarminConnectAccounts
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.garminconnect.GarminConnect
import dk.nextstep.runningcoach.garminconnect.GarminKeyRejectedException
import dk.nextstep.runningcoach.garminconnect.GarminUnavailableException
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

class TrainingPlanNotFoundException(trainingPlan: String) : RuntimeException("Training plan '$trainingPlan' does not exist")

class WorkoutNotFoundException(trainingPlan: String, workout: String) :
    RuntimeException("Workout '$workout' does not exist in training plan '$trainingPlan'")

/** CMD-04 requires the workout to be completed with CMD-01 (VIEW-05 is fed by EVT-02). */
class WorkoutNotCompletedException(workout: String) : RuntimeException("Workout '$workout' is not completed")

/** The workout already has a Completed activity (EVT-05); it is only removed with CMD-02. */
class CompletedActivityAlreadySetException(workout: String) :
    RuntimeException("Workout '$workout' already has a Completed activity")

class InvalidCompletedActivityException(message: String) : RuntimeException(message)

/**
 * Published when EVT-04 "Workout completed with Garmin activity" or EVT-05 "Workout completed manually" has been stored, so
 * Feature-012 SVC-01 "Coach" can react (stimuli EVT-01 and EVT-02).
 */
data class CompletedActivityRecorded(val trainingPlan: String, val workout: String)

/** Published when EVT-03 "Workout completion undone" has been stored (Feature-002 SVC-02, stimulus EVT-10). */
data class CompletionUndoneRecorded(val trainingPlan: String, val workout: String)

// Rejections of CMD-03 "Complete with Garmin activity". The messages are shown to the athlete.

/** The workout is already completed; CMD-02 must undo it before a Garmin activity can be chosen. */
class WorkoutAlreadyCompletedException : RuntimeException("The workout is already completed.")

/** "A Garmin activity completes at most one workout": the activity has already been chosen for a workout. */
class GarminActivityAlreadyChosenException : RuntimeException("The Garmin activity has already been chosen for a workout.")

/** Garmin Connect is not connected, the key has expired, or Garmin rejects it (Feature-008). */
class ConnectGarminAgainException :
    RuntimeException("Connect Garmin again. You can still complete the workout without a Garmin activity.")

/** Garmin Connect could not be reached. */
class GarminConnectUnavailableException :
    RuntimeException("Garmin Connect could not be reached. Try again, or complete the workout without a Garmin activity.")

/** The activity cannot be chosen, e.g. because it is not a run from the last 7 days. */
class InvalidGarminActivityException(message: String) : RuntimeException(message)

/** CMD-03 or CMD-05: the run has already completed a workout, from a file or from the Garmin list (Feature-004 version 28). */
class ActivityAlreadyChosenException : RuntimeException("The run has already completed a workout.")

@Service
@Profile(Apps.ATHLETE)
class CompleteWorkoutService(
    private val eventStore: EventStore,
    private val trainingPlans: TrainingPlans,
    private val jsonMapper: JsonMapper,
    private val garminConnect: GarminConnect,
    private val garminConnectAccounts: GarminConnectAccounts,
    private val chosenGarminActivities: ChosenGarminActivities,
    private val publisher: ApplicationEventPublisher,
    private val workoutCompletions: WorkoutCompletions,
    private val consents: HealthDataConsents,
) {

    /**
     * CMD-01 "Mark workout completed": AGG-01 Workout → EVT-02 "Workout completed" (US-01).
     * If the workout is already completed, no new Event is recorded.
     */
    fun markWorkoutCompleted(trainingPlan: String, workout: String) {
        val planned = plannedWorkout(trainingPlan, workout)
        val completion = completion(workout)
        if (completion.completed) return
        eventStore.append(
            WorkoutCompletion.streamId(workout),
            completion.version,
            listOf(NewEvent(WorkoutCompleted.TYPE, WorkoutCompleted(trainingPlan, workout, planned.week, planned.day))),
        )
    }

    /**
     * CMD-03 "Complete with Garmin activity": EXT-01 "Garmin Connect" → AGG-03 "Completed activity" → EVT-04 "Workout
     * completed with Garmin activity" (US-02). The athlete chooses the activity in the Garmin list; NextStep does not match
     * by itself.
     *
     * The activity is fetched from Garmin Connect with the athlete's connected key (Feature-008) and recorded as the
     * workout's Completed activity, so the workout is completed. An activity that has already been chosen cannot be chosen
     * again, and nothing is recorded. As in the list, only runs from the last 7 days up to and including [today] can be
     * chosen. Without a connection, with an expired key, or when Garmin rejects the key, CMD-03 is rejected with "Connect
     * Garmin again"; the athlete can still use CMD-01.
     */
    fun completeWithGarminActivity(athlete: Athlete, trainingPlan: String, workout: String, garminActivityId: Long, today: LocalDate) {
        consents.require(athlete)
        plannedWorkout(trainingPlan, workout)
        if (completion(workout).completed) throw WorkoutAlreadyCompletedException()
        if (chosenGarminActivities.chosen(listOf(garminActivityId)).isNotEmpty()) throw GarminActivityAlreadyChosenException()
        val key = garminConnectAccounts.connectedKey(athlete, today) ?: throw ConnectGarminAgainException()
        val activity = try {
            garminConnect.activity(key, garminActivityId)
        } catch (e: GarminKeyRejectedException) {
            throw ConnectGarminAgainException()
        } catch (e: GarminUnavailableException) {
            throw GarminConnectUnavailableException()
        } ?: throw InvalidGarminActivityException("The Garmin activity was not found in Garmin Connect.")
        if (!activity.running) throw InvalidGarminActivityException("Only a run can complete a workout. Choose a run from the last 7 days.")
        if (activity.start?.toLocalDate()?.let { it in GarminActivityList.from(today)..today } != true) {
            throw InvalidGarminActivityException("Choose a run from the last 7 days.")
        }
        if (activity.start != null && chosenGarminActivities.chosenStarts(athlete.username, listOf(activity.start)).isNotEmpty()) throw ActivityAlreadyChosenException()
        // Version 29: the original FIT file gives the run periods and running dynamics, like an uploaded file.
        val fileActivity = garminConnect.activityFile(key, garminActivityId)?.let { bytes ->
            try {
                fileActivity(ActivityFiles.read(bytes), plannedWorkout(trainingPlan, workout), effort = null, feel = null)
            } catch (e: InvalidActivityFileException) {
                null
            }
        }
        val event = WorkoutCompletedWithGarminActivity(trainingPlan, workout, GarminCompletedActivity.from(activity), fileActivity)
        // The choice and the completion are checked again under a lock on the activity, so two concurrent CMD-03 do not choose the same one.
        chosenGarminActivities.whileLocked(garminActivityId) {
            if (chosenGarminActivities.chosen(listOf(garminActivityId)).isNotEmpty()) throw GarminActivityAlreadyChosenException()
            val completion = completion(workout)
            if (completion.completed) throw WorkoutAlreadyCompletedException()
            eventStore.append(
                WorkoutCompletion.streamId(workout),
                completion.version,
                listOf(NewEvent(WorkoutCompletedWithGarminActivity.TYPE, event)),
            )
        }
        publisher.publishEvent(CompletedActivityRecorded(trainingPlan, workout))
    }

    /**
     * CMD-05 "Complete with activity file": AGG-05 Completed activity → EVT-06 "Workout completed with activity file". The
     * FIT or TCX file is read (Feature-004, the rules on CMD-05 and AGG-05) and not kept. [effort] and [feel] are what the
     * athlete entered; they take precedence over the file's. Rejected without consent to health data (Feature-016), for a
     * completed workout, a file that cannot be used, and a run that has already completed a workout.
     */
    fun completeWithActivityFile(trainingPlan: String, workout: String, bytes: ByteArray, effort: Int?, feel: Int?) {
        requireConsent(trainingPlan)
        val planned = plannedWorkout(trainingPlan, workout)
        if (completion(workout).completed) throw WorkoutAlreadyCompletedException()
        if (effort != null && effort !in 1..10) throw InvalidCompletedActivityException("Effort must be from 1 to 10")
        if (feel != null && feel !in FEEL) throw InvalidCompletedActivityException("Feel must be Very weak, Weak, Normal, Strong or Very strong")
        if (bytes.size > ActivityFiles.MAX_BYTES) throw InvalidActivityFileException("The file is larger than 10 MB.")
        val activity = fileActivity(ActivityFiles.read(bytes), planned, effort, feel)
        val owner = trainingPlans.latest(trainingPlan)?.athlete.orEmpty()
        chosenGarminActivities.whileLocked("activity-start:$owner:${activity.start}") {
            if (chosenGarminActivities.chosenStarts(owner, listOf(activity.start)).isNotEmpty()) throw ActivityAlreadyChosenException()
            val completion = completion(workout)
            if (completion.completed) throw WorkoutAlreadyCompletedException()
            eventStore.append(
                WorkoutCompletion.streamId(workout),
                completion.version,
                listOf(NewEvent(WorkoutCompletedWithActivityFile.TYPE, WorkoutCompletedWithActivityFile(trainingPlan, workout, activity))),
            )
        }
        publisher.publishEvent(CompletedActivityRecorded(trainingPlan, workout))
    }

    /** AGG-05 from a read file: the summary, the periods matched to the planned steps and samples every 10 seconds. */
    private fun fileActivity(parsed: ParsedActivity, planned: Workout, effort: Int?, feel: Int?): FileCompletedActivity {
        val steps = PlannedSteps.flatten(planned).map { PlannedStep(it.ref, it.kind, it.durationSec, it.distanceM, it.pace) }
        val (matching, periods) = ActivityPeriods.match(parsed, steps)
        fun dec(value: Double?, scale: Int) = value?.let { BigDecimal(it).setScale(scale, RoundingMode.HALF_UP) }
        return FileCompletedActivity(
            fileType = parsed.fileType.name,
            start = LocalDateTime.ofInstant(parsed.start, ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS),
            device = parsed.device,
            distance = BigDecimal(parsed.distanceM).divide(BigDecimal(1000), 2, RoundingMode.HALF_UP),
            duration = parsed.durationSec.toLong(),
            movingTime = parsed.movingTimeSec?.toLong(),
            averagePace = if (parsed.distanceM >= 50) ((parsed.movingTimeSec ?: parsed.durationSec) * 1000.0 / parsed.distanceM).roundToInt() else null,
            averageHr = parsed.avgHr,
            maxHr = parsed.maxHr,
            cadence = parsed.cadenceSpm,
            elevationGain = parsed.elevationGainM,
            elevationLoss = parsed.elevationLossM,
            aerobicEffect = dec(parsed.aerobicEffect, 1),
            anaerobicEffect = dec(parsed.anaerobicEffect, 1),
            effort = effort ?: parsed.effort,
            feel = feel ?: parsed.feel,
            periodMatching = matching.name,
            periods = periods.map { p ->
                CompletedPeriod(
                    kind = p.kind,
                    plannedStep = p.plannedStepRef,
                    startOffset = p.startOffsetSec,
                    duration = p.durationSec,
                    distance = p.distanceM.roundToInt(),
                    averagePace = p.avgPaceSecPerKm,
                    averageHr = p.avgHr,
                    maxHr = p.maxHr,
                    cadence = p.cadenceSpm,
                    strideLength = dec(p.strideLengthM, 2),
                    groundContactTime = p.groundContactMs?.roundToInt(),
                    groundContactBalance = dec(p.groundContactBalancePct, 1),
                    verticalOscillation = dec(p.verticalOscillationCm, 1),
                    verticalRatio = dec(p.verticalRatioPct, 1),
                    elevationGain = p.elevationGainM,
                    elevationLoss = p.elevationLossM,
                )
            },
            samples = ActivityPeriods.downsample(parsed, 10).map { s ->
                CompletedSample(
                    offset = s.offsetSec,
                    hr = s.hr,
                    pace = s.speedMps?.takeIf { it > 0.5 }?.let { (1000 / it).roundToInt() },
                    cadence = s.cadenceSpm,
                    altitude = s.altitudeM?.roundToInt(),
                )
            },
        )
    }

    /**
     * CMD-02 "Undo workout completion": AGG-02 Workout → EVT-03 "Workout completion undone" (US-03).
     * Also removes the workout's Completed activity, so a Garmin activity can be chosen again. If the workout is not
     * completed, no new Event is recorded.
     */
    fun undoWorkoutCompletion(trainingPlan: String, workout: String) {
        val planned = plannedWorkout(trainingPlan, workout)
        val completion = completion(workout)
        if (!completion.completed) return
        eventStore.append(
            WorkoutCompletion.streamId(workout),
            completion.version,
            listOf(
                NewEvent(
                    WorkoutCompletionUndone.TYPE,
                    WorkoutCompletionUndone(trainingPlan, workout, planned.week, planned.day),
                ),
            ),
        )
        publisher.publishEvent(CompletionUndoneRecorded(trainingPlan, workout))
    }

    /**
     * CMD-04 "Set completed activity details": AGG-04 Completed activity → EVT-05 "Workout completed manually"
     * (US-04). The athlete enters Duration and Distance in VIEW-05 after CMD-01. A workout that is completed with a Garmin
     * activity (EVT-04) already has its Completed activity (AGG-03).
     */
    fun setCompletedActivityDetails(trainingPlan: String, workout: String, details: CompletedActivity) {
        requireConsent(trainingPlan)
        if (details.duration <= 0) throw InvalidCompletedActivityException("Duration must be greater than 0")
        if (details.distance <= BigDecimal.ZERO) throw InvalidCompletedActivityException("Distance must be greater than 0")
        if (details.effort != null && details.effort !in 1..10) throw InvalidCompletedActivityException("Effort must be from 1 to 10")
        if (details.feel != null && details.feel !in FEEL) throw InvalidCompletedActivityException("Feel must be Very weak, Weak, Normal, Strong or Very strong")
        plannedWorkout(trainingPlan, workout)
        val completion = completion(workout)
        if (!completion.completed) throw WorkoutNotCompletedException(workout)
        if (completion.completedActivity != null || completion.garminActivity != null) throw CompletedActivityAlreadySetException(workout)
        eventStore.append(
            WorkoutCompletion.streamId(workout),
            completion.version,
            listOf(
                NewEvent(
                    WorkoutCompletedManually.TYPE,
                    WorkoutCompletedManually(trainingPlan, workout, details.duration, details.distance, details.effort, details.feel),
                ),
            ),
        )
        publisher.publishEvent(CompletedActivityRecorded(trainingPlan, workout))
    }

    fun completion(workout: String): WorkoutCompletion = workoutCompletions.completion(workout)

    /** Feature-016: CMD-03, CMD-04 and CMD-05 are rejected while the owner of [trainingPlan] has no consent to health data. */
    private fun requireConsent(trainingPlan: String) {
        val owner = trainingPlans.latest(trainingPlan)?.athlete ?: return
        if (!consents.consent(owner).consent) throw HealthDataConsentRequiredException()
    }

    /** Completion for several workouts at once, e.g. all in a training plan. */
    fun completions(workouts: Collection<String>): Map<String, WorkoutCompletion> = workoutCompletions.completions(workouts)

    private fun plannedWorkout(trainingPlan: String, workout: String): Workout {
        val plan = trainingPlans.find(trainingPlan) ?: throw TrainingPlanNotFoundException(trainingPlan)
        return plan.workout(workout) ?: throw WorkoutNotFoundException(trainingPlan, workout)
    }
}

/** Feel as Garmin stores it: Very weak 0, Weak 25, Normal 50, Strong 75 and Very strong 100 (Feature-004). */
private val FEEL = setOf(0, 25, 50, 75, 100)
