package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-003 EVT-02 "Training plan updated": recorded both when the training plan is created and when it is
 * updated. The event holds the whole training plan (AGG-03) with all workouts (AGG-02).
 *
 * [athlete] is the username of the athlete the training plan belongs to (Feature-001: the athlete who is logged in), so
 * SVC-01 "Training plan engine" can find the athlete's training plan. It is null in events from before the engine and in
 * training plans that do not belong to an athlete (e.g. the tests' own).
 */
data class TrainingPlanUpdated(val trainingPlan: TrainingPlan, val athlete: String? = null) {
    companion object {
        const val TYPE = "TrainingPlanUpdated"
    }
}

/**
 * A version of a training plan as an EVT-02 in the event store describes it: [version] is the event's version in the
 * stream and [position] its place in the global order, so SVC-01 can see whether stimuli have arrived since.
 */
data class StoredTrainingPlan(val trainingPlan: TrainingPlan, val athlete: String?, val version: Long, val position: Long)

/**
 * Training plans in the event store. Each training plan has its own stream, `training-plan:<id>`, and its
 * latest EVT-02 "Training plan updated" is the current version.
 */
@Component
class TrainingPlans(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    /** Records EVT-02 "Training plan updated" for [trainingPlan] on top of the stream's current version. */
    fun record(trainingPlan: TrainingPlan, athlete: Athlete? = null) = record(trainingPlan, version(trainingPlan.id), athlete)

    /** Records EVT-02 "Training plan updated" for [trainingPlan]. [expectedVersion] is 0 for a new training plan. */
    fun record(trainingPlan: TrainingPlan, expectedVersion: Long, athlete: Athlete? = null) {
        eventStore.append(
            streamId(trainingPlan.id),
            expectedVersion,
            listOf(NewEvent(TrainingPlanUpdated.TYPE, TrainingPlanUpdated(trainingPlan, athlete?.username))),
        )
    }

    /** The training plan with [id] as the latest EVT-02 describes it, or null if it does not exist. */
    fun find(id: String): TrainingPlan? = latest(id)?.trainingPlan

    /** The latest version of the training plan with [id]. */
    fun latest(id: String): StoredTrainingPlan? =
        eventStore.lastEvent(streamId(id))?.takeIf { it.type == TrainingPlanUpdated.TYPE }?.let(::stored)

    /**
     * [athlete]'s training plan: the latest EVT-02 that belongs to the athlete, when it is built from Plan-rules.md (the
     * weeks have a role). Training plans from before version 31 – the previously imported 5k-2026, which has been removed
     * from the solution – are not built from the rules and are not used; the event store is append-only, so they are still
     * there. Then SVC-01 builds a new one.
     */
    fun ofAthlete(athlete: Athlete): StoredTrainingPlan? =
        eventStore.lastEventOfTypeWithValue(TrainingPlanUpdated.TYPE, listOf("athlete"), athlete.username)?.let(::stored)
            ?.takeIf { stored -> stored.trainingPlan.weeks.any { it.role != null } }

    private fun version(id: String): Long = eventStore.lastEvent(streamId(id))?.version ?: 0L

    private fun stored(event: RecordedEvent): StoredTrainingPlan =
        jsonMapper.readValue(event.data, TrainingPlanUpdated::class.java)
            .let { StoredTrainingPlan(it.trainingPlan, it.athlete, event.version, event.position) }

    companion object {
        fun streamId(trainingPlan: String) = "training-plan:$trainingPlan"
    }
}
