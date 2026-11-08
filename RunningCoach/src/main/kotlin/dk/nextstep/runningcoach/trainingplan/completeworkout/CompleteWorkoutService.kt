package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount.GarminConnectAccounts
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
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

class TrainingPlanNotFoundException(trainingPlan: String) : RuntimeException("Training plan '$trainingPlan' findes ikke")

class WorkoutNotFoundException(trainingPlan: String, workout: String) :
    RuntimeException("Workout '$workout' findes ikke i training plan '$trainingPlan'")

/** CMD-04 kræver, at workouten er completed med CMD-01 (VIEW-05 er fødet af EVT-02). */
class WorkoutNotCompletedException(workout: String) : RuntimeException("Workout '$workout' er ikke completed")

/** Workouten har allerede en Completed activity (EVT-05); den fjernes kun med CMD-02. */
class CompletedActivityAlreadySetException(workout: String) :
    RuntimeException("Workout '$workout' har allerede en Completed activity")

class InvalidCompletedActivityException(message: String) : RuntimeException(message)

// Afvisninger af CMD-03 "Complete with Garmin activity". Beskederne vises atleten og er derfor på engelsk.

/** Workouten er allerede completed; CMD-02 skal fortryde det, før en Garmin activity kan vælges. */
class WorkoutAlreadyCompletedException : RuntimeException("The workout is already completed.")

/** "A Garmin activity completes at most one workout": aktiviteten er allerede valgt til en workout. */
class GarminActivityAlreadyChosenException : RuntimeException("The Garmin activity has already been chosen for a workout.")

/** Garmin Connect er ikke forbundet, nøglen er udløbet, eller Garmin afviser den (Feature-008). */
class ConnectGarminAgainException :
    RuntimeException("Connect Garmin again. You can still complete the workout without a Garmin activity.")

/** Garmin Connect kunne ikke nås. */
class GarminConnectUnavailableException :
    RuntimeException("Garmin Connect could not be reached. Try again, or complete the workout without a Garmin activity.")

/** Aktiviteten kan ikke vælges, f.eks. fordi den ikke er en løbetur fra de seneste 7 dage. */
class InvalidGarminActivityException(message: String) : RuntimeException(message)

@Service
class CompleteWorkoutService(
    private val eventStore: EventStore,
    private val trainingPlans: TrainingPlans,
    private val jsonMapper: JsonMapper,
    private val garminConnect: GarminConnect,
    private val garminConnectAccounts: GarminConnectAccounts,
    private val chosenGarminActivities: ChosenGarminActivities,
) {

    /**
     * CMD-01 "Mark workout completed": AGG-01 Workout → EVT-02 "Workout completed" (US-01).
     * Er workouten allerede completed, gemmes intet nyt Event.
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
     * completed with Garmin activity" (US-02). Atleten vælger aktiviteten i Garmin-listen; NextStep matcher ikke selv.
     *
     * Aktiviteten hentes fra Garmin Connect med atletens forbundne nøgle (Feature-008) og gemmes som Completed activity for
     * workouten, som dermed er completed. En aktivitet, der allerede er valgt, kan ikke vælges igen, og intet gemmes. Som i
     * listen kan kun løb fra de seneste 7 dage til og med [today] vælges. Uden forbindelse, med en udløbet nøgle, eller når
     * Garmin afviser nøglen, afvises CMD-03 med "Connect Garmin again"; atleten kan stadig bruge CMD-01.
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
        // Valget og completion tjekkes igen under en lås på aktiviteten, så to samtidige CMD-03 ikke vælger den samme.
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
    }

    /**
     * CMD-02 "Undo workout completion": AGG-02 Workout → EVT-03 "Workout completion undone" (US-03).
     * Fjerner også workoutens Completed activity, så en Garmin activity kan vælges igen. Er workouten ikke completed,
     * gemmes intet nyt Event.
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
    }

    /**
     * CMD-04 "Set completed activity details": AGG-04 Completed activity → EVT-05 "Workout completed manually"
     * (US-04). Atleten taster Duration og Distance i VIEW-05 efter CMD-01. En workout, der er completed med en Garmin
     * activity (EVT-04), har allerede sin Completed activity (AGG-03).
     */
    fun setCompletedActivityDetails(trainingPlan: String, workout: String, details: CompletedActivity) {
        if (details.duration <= 0) throw InvalidCompletedActivityException("Duration skal være større end 0")
        if (details.distance <= BigDecimal.ZERO) throw InvalidCompletedActivityException("Distance skal være større end 0")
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
                    WorkoutCompletedManually(trainingPlan, workout, details.duration, details.distance),
                ),
            ),
        )
    }

    fun completion(workout: String): WorkoutCompletion =
        WorkoutCompletion.from(workout, eventStore.readStream(WorkoutCompletion.streamId(workout)), jsonMapper)

    /** Completion for flere workouts på én gang, f.eks. alle i en training plan. */
    fun completions(workouts: Collection<String>): Map<String, WorkoutCompletion> {
        val streams = eventStore.readStreams(workouts.map(WorkoutCompletion::streamId))
        return workouts.associateWith { WorkoutCompletion.from(it, streams[WorkoutCompletion.streamId(it)].orEmpty(), jsonMapper) }
    }

    private fun plannedWorkout(trainingPlan: String, workout: String): Workout {
        val plan = trainingPlans.find(trainingPlan) ?: throw TrainingPlanNotFoundException(trainingPlan)
        return plan.workout(workout) ?: throw WorkoutNotFoundException(trainingPlan, workout)
    }
}
