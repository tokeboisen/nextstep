package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.trainingplan.coachfeedback.CoachFeedbackWritten
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context Training, use case "Complete workout": ProducktOwner/contexts/training/features/Feature-004-complete-workout.md

/**
 * The completion of workouts (Feature-004) with the latest coach feedback (Feature-012), read from the event store. The
 * Athlete app owns the workout streams and Coach the coach-feedback streams; each app has the other's as copies from
 * the event river, so both read completions the same way.
 */
@Component
class WorkoutCompletions(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun completion(workout: String): WorkoutCompletion = completions(listOf(workout)).getValue(workout)

    /** Completion for several workouts at once, e.g. all in a training plan. */
    fun completions(workouts: Collection<String>): Map<String, WorkoutCompletion> {
        val streams = eventStore.readStreams(workouts.map(WorkoutCompletion::streamId) + workouts.map(WorkoutCompletion::coachFeedbackStreamId))
        return workouts.associateWith { workout ->
            val completion = WorkoutCompletion.from(workout, streams[WorkoutCompletion.streamId(workout)].orEmpty(), jsonMapper)
            completion.copy(coachFeedback = latestFeedback(completion, streams[WorkoutCompletion.coachFeedbackStreamId(workout)].orEmpty()))
        }
    }

    /** The latest feedback written since the workout was last completed; none after the completion has been undone. */
    private fun latestFeedback(completion: WorkoutCompletion, events: List<RecordedEvent>): CoachFeedbackWritten? {
        if (!completion.completed) return null
        return events.lastOrNull { it.type == CoachFeedbackWritten.TYPE }
            ?.let { jsonMapper.readValue(it.data, CoachFeedbackWritten::class.java) }
            ?.takeIf { (it.completionVersion ?: 0L) >= completion.completedVersion }
    }
}
