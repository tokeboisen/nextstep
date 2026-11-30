package dk.nextstep.runningcoach.trainingplan.completeworkout

import org.springframework.beans.factory.ObjectProvider
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlanPrerequisites
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlanEngine
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * The read side for VIEW-01/VIEW-03 "Training plan". `date` is today's date for the athlete (the web app sends it,
 * also when ?date=YYYY-MM-DD replaces it); without `date` the server's date is used.
 */
@RestController
@Profile(Apps.ATHLETE)
class TrainingPlanController(
    private val views: TrainingPlanViews,
    private val athletes: Athletes,
    private val prerequisites: PlanPrerequisites,
    /** Feature-003 SVC-01 when Coach runs in the same app; on its own, Coach reacts to the Events on the river. */
    private val engine: ObjectProvider<TrainingPlanEngine>,
) {

    /**
     * The athlete's training plan. Before it is shown, Feature-003 SVC-01 "Training plan engine" reacts to the stimuli that
     * have arrived since the athlete's training plan was last calculated (B6: one calculation after a Save), with `date` as
     * today's date. 204 No Content: the athlete has no training plan yet (see `/api/training-plan/missing`).
     */
    @GetMapping("/api/training-plan")
    fun current(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): ResponseEntity<TrainingPlanView> {
        val today = date ?: LocalDate.now()
        val athlete = athletes.find(principal.name) ?: return ResponseEntity.noContent().build()
        engine.ifAvailable { it.reactToStimuli(athlete, today) }
        return views.current(athlete, today)?.let { ResponseEntity.ok(it) } ?: ResponseEntity.noContent().build()
    }

    /**
     * What the athlete is missing before SVC-01 can build a training plan (Plan-rules.md): primary goal (Feature-006), LT HR
     * and LT pace, available days and weekly distance (Feature-002).
     */
    @GetMapping("/api/training-plan/missing")
    fun missing(principal: Principal): List<String> = athletes.find(principal.name)?.let(prerequisites::missing).orEmpty()

    @GetMapping("/api/training-plans/{trainingPlan}")
    fun trainingPlan(
        @PathVariable trainingPlan: String,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
    ): TrainingPlanView = views.find(trainingPlan, date ?: LocalDate.now()) ?: throw TrainingPlanNotFoundException(trainingPlan)
}
