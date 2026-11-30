package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.eventstore.EventsAppended
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.Athletes
import jakarta.annotation.PreDestroy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

// Bounded context Coaching, use case "Calculate training plan": ProducktOwner/contexts/coaching/features/Feature-003-calculate-training-plan.md

/**
 * The stimuli of SVC-01 "Training plan engine" from the Athlete app: a changed goal or running profile (streams `goal:`
 * and `athlete-profile:`) arrives in Coach as a copy from the event river, and the engine recalculates the athlete's
 * training plan ([TrainingPlanEngine.reactToStimuli]). The athlete often changes several things in a row, so the engine
 * waits [delayMs] after the latest change before it reacts. Can be switched off with
 * `runningcoach.training-plan.automatic=false` (the tests do; they call the engine directly).
 */
@Component
@Profile(Apps.COACH)
class TrainingPlanTrigger(
    private val engine: TrainingPlanEngine,
    private val athletes: Athletes,
    @Value("\${runningcoach.training-plan.automatic:true}") private val automatic: Boolean,
    @Value("\${runningcoach.training-plan.delay-ms:2000}") private val delayMs: Long,
) {
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val pending = ConcurrentHashMap<String, ScheduledFuture<*>>()

    @EventListener
    fun onEventsAppended(appended: EventsAppended) {
        if (!automatic || appended.category !in STIMULI) return
        val username = appended.streamId.substringAfter(':')
        pending.compute(username) { _, previous ->
            previous?.cancel(false)
            scheduler.schedule({ react(username) }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun react(username: String) {
        pending.remove(username)
        try {
            val athlete = athletes.find(username) ?: return
            if (engine.reactToStimuli(athlete)) log.info("Training plan calculated for {}", username)
        } catch (e: RuntimeException) {
            log.warn("The training plan for {} could not be calculated: {}", username, e.message)
        }
    }

    @PreDestroy
    fun stop() {
        scheduler.shutdownNow()
    }

    private companion object {
        val STIMULI = setOf("goal", "athlete-profile")
        val log = LoggerFactory.getLogger(TrainingPlanTrigger::class.java)
    }
}
