package dk.nextstep.runningcoach.trainingplan.viewathletestatistics

import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlanEngine
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * The read side for VIEW-01 "Statistics". `date` is today's date for the athlete (the web app sends it, also when
 * ?date=YYYY-MM-DD replaces it); without `date` the server's date is used. 204 No Content: the athlete has no training plan.
 */
@RestController
@Profile(Apps.ATHLETE)
class StatisticsController(
    private val views: AthleteStatisticsViews,
    private val athletes: Athletes,
    /** Feature-003 SVC-01 when Coach runs in the same app; on its own, Coach reacts to the Events on the river. */
    private val engine: ObjectProvider<TrainingPlanEngine>,
) {

    @GetMapping("/api/statistics")
    fun statistics(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): ResponseEntity<StatisticsView> {
        val today = date ?: LocalDate.now()
        val athlete = athletes.find(principal.name) ?: return ResponseEntity.noContent().build()
        // The statistics read the same training plan as the tab "Plan", so SVC-01 first reacts to new stimuli (Feature-003).
        engine.ifAvailable { it.reactToStimuli(athlete, today) }
        return views.current(athlete, today)?.let { ResponseEntity.ok(it) } ?: ResponseEntity.noContent().build()
    }
}
