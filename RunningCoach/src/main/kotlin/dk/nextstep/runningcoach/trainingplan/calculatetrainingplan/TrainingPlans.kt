package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-003 EVT-02 "Training plan updated": gemmes både, når training planen oprettes, og når den
 * opdateres. Eventet holder hele training planen (AGG-03) med alle workouts (AGG-02).
 *
 * [athlete] er brugernavnet på den atlet, training planen hører til (Feature-001: den atlet, der er logget ind), så
 * SVC-01 "Training plan engine" kan finde atletens training plan. Det er null i events fra før motoren og i training
 * plans, som ikke hører til en atlet (f.eks. testenes egne).
 */
data class TrainingPlanUpdated(val trainingPlan: TrainingPlan, val athlete: String? = null) {
    companion object {
        const val TYPE = "TrainingPlanUpdated"
    }
}

/**
 * En udgave af en training plan, som et EVT-02 i event store beskriver: [version] er eventets version i streamen og
 * [position] dets plads i den globale rækkefølge, så SVC-01 kan se, om der er kommet stimuli siden.
 */
data class StoredTrainingPlan(val trainingPlan: TrainingPlan, val athlete: String?, val version: Long, val position: Long)

/**
 * Training plans i event store. Hver training plan har sin egen stream, `training-plan:<id>`, og dens
 * seneste EVT-02 "Training plan updated" er den gældende udgave. Den første er den importerede udgave.
 */
@Component
class TrainingPlans(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    /** Gemmer EVT-02 "Training plan updated" for [trainingPlan] oven på streamens nuværende version. */
    fun record(trainingPlan: TrainingPlan, athlete: Athlete? = null) = record(trainingPlan, version(trainingPlan.id), athlete)

    /** Gemmer EVT-02 "Training plan updated" for [trainingPlan]. [expectedVersion] er 0 for en ny training plan. */
    fun record(trainingPlan: TrainingPlan, expectedVersion: Long, athlete: Athlete? = null) {
        eventStore.append(
            streamId(trainingPlan.id),
            expectedVersion,
            listOf(NewEvent(TrainingPlanUpdated.TYPE, TrainingPlanUpdated(trainingPlan, athlete?.username))),
        )
    }

    /** Training planen med [id], som den seneste EVT-02 beskriver den, eller null, hvis den ikke findes. */
    fun find(id: String): TrainingPlan? = latest(id)?.trainingPlan

    /** Den seneste udgave af training planen med [id]. */
    fun latest(id: String): StoredTrainingPlan? =
        eventStore.lastEvent(streamId(id))?.takeIf { it.type == TrainingPlanUpdated.TYPE }?.let(::stored)

    /** Den første udgave af training planen med [id]: den importerede, som SVC-01 beregner ud fra. */
    fun imported(id: String): TrainingPlan? =
        eventStore.firstEvent(streamId(id))?.takeIf { it.type == TrainingPlanUpdated.TYPE }?.let(::stored)?.trainingPlan

    /**
     * Den aktuelle training plan: den, der senest fik EVT-02 "Training plan updated". Appen har kun den foruddefinerede
     * atlet (Feature-001), så VIEW-01 viser den, der senest er opdateret.
     */
    fun current(): TrainingPlan? = eventStore.lastEventOfType(TrainingPlanUpdated.TYPE)?.let(::stored)?.trainingPlan

    /**
     * [athlete]s training plan: den seneste EVT-02, der hører til atleten. Den foruddefinerede atlets training plan blev
     * importeret som 5k-2026 (Feature-001) før motoren, uden atlet i eventet; den bruges, til motoren har gemt den igen.
     */
    fun ofAthlete(athlete: Athlete): StoredTrainingPlan? =
        eventStore.lastEventOfTypeWithValue(TrainingPlanUpdated.TYPE, listOf("athlete"), athlete.username)?.let(::stored)
            ?: latest(TrainingPlanImport.SEED_ID).takeIf { athlete == Athletes.PREDEFINED }

    /** Om der findes mindst én training plan. */
    fun any(): Boolean = eventStore.lastEventOfType(TrainingPlanUpdated.TYPE) != null

    private fun version(id: String): Long = eventStore.lastEvent(streamId(id))?.version ?: 0L

    private fun stored(event: RecordedEvent): StoredTrainingPlan =
        jsonMapper.readValue(event.data, TrainingPlanUpdated::class.java)
            .let { StoredTrainingPlan(it.trainingPlan, it.athlete, event.version, event.position) }

    companion object {
        fun streamId(trainingPlan: String) = "training-plan:$trainingPlan"
    }
}
