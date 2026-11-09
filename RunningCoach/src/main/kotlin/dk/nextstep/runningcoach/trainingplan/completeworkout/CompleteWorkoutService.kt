package dk.nextstep.runningcoach.trainingplan.completeworkout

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

@Service
class CompleteWorkoutService(
    private val eventStore: EventStore,
    private val trainingPlans: TrainingPlans,
    private val jsonMapper: JsonMapper,
    private val garminConnect: GarminConnect,
    private val garminConnectAccounts: GarminConnectAccounts,
    private val chosenGarminActivities: ChosenGarminActivities,
    private val publisher: ApplicationEventPublisher,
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
        val event = WorkoutCompletedWithGarminActivity(trainingPlan, workout, GarminCompletedActivity.from(activity))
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

    fun completion(workout: String): WorkoutCompletion =
        WorkoutCompletion.from(workout, eventStore.readStream(WorkoutCompletion.streamId(workout)), jsonMapper)

    /** Completion for several workouts at once, e.g. all in a training plan. */
    fun completions(workouts: Collection<String>): Map<String, WorkoutCompletion> {
        val streams = eventStore.readStreams(workouts.map(WorkoutCompletion::streamId))
        return workouts.associateWith { WorkoutCompletion.from(it, streams[WorkoutCompletion.streamId(it)].orEmpty(), jsonMapper) }
    }

    private fun plannedWorkout(trainingPlan: String, workout: String): Workout {
        val plan = trainingPlans.find(trainingPlan) ?: throw TrainingPlanNotFoundException(trainingPlan)
        return plan.workout(workout) ?: throw WorkoutNotFoundException(trainingPlan, workout)
    }
}

/** Feel as Garmin stores it: Very weak 0, Weak 25, Normal 50, Strong 75 and Very strong 100 (Feature-004). */
private val FEEL = setOf(0, 25, 50, 75, 100)
