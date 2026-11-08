package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlanEngine
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * Læsesiden til VIEW-01/VIEW-03 "Training plan". `date` er dagens dato hos atleten (web-appen sender den,
 * også når ?date=YYYY-MM-DD erstatter den); uden `date` bruges serverens dato.
 */
@RestController
class TrainingPlanController(
    private val views: TrainingPlanViews,
    private val athletes: Athletes,
    private val engine: TrainingPlanEngine,
) {

    /**
     * Den aktuelle training plan. Før den vises, reagerer Feature-003 SVC-01 "Training plan engine" på de stimuli, der er
     * kommet, siden atletens training plan sidst blev beregnet (B6: én beregning efter et Save), med `date` som dagens dato.
     */
    @GetMapping("/api/training-plan")
    fun current(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): TrainingPlanView {
        val today = date ?: LocalDate.now()
        athletes.find(principal.name)?.let { engine.reactToStimuli(it, today) }
        return views.current(today) ?: throw TrainingPlanNotFoundException("(aktuel)")
    }

    @GetMapping("/api/training-plans/{trainingPlan}")
    fun trainingPlan(
        @PathVariable trainingPlan: String,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
    ): TrainingPlanView = views.find(trainingPlan, date ?: LocalDate.now()) ?: throw TrainingPlanNotFoundException(trainingPlan)
}
