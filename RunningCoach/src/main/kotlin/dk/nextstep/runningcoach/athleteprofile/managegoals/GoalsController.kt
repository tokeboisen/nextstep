package dk.nextstep.runningcoach.athleteprofile.managegoals

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * VIEW-01 "Goals" and its commands for the logged-in athlete. VIEW-01 only performs the commands whose data has
 * changed; each command responds 204 No Content or 400 with the reason in `detail`.
 */
@RestController
@Profile(Apps.ATHLETE)
@RequestMapping("/api/goals")
class GoalsController(
    private val athletes: Athletes,
    private val service: ManageGoalsService,
    private val views: GoalsViews,
) {

    @GetMapping
    fun view(principal: Principal): GoalsView = views.view(athlete(principal))

    /** CMD-01 "Set primary goal" → EVT-02 "Primary goal set". */
    @PostMapping("/set-primary-goal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setPrimaryGoal(principal: Principal, @RequestBody command: SetPrimaryGoal) {
        service.setPrimaryGoal(athlete(principal), command)
    }

    /** CMD-02 "Plan test races" → EVT-03 "Test races planned". */
    @PostMapping("/plan-test-races")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun planTestRaces(principal: Principal, @RequestBody command: PlanTestRaces) {
        service.planTestRaces(athlete(principal), command)
    }

    /** CMD-05 "Set plan start" → EVT-06 "Plan start set". */
    @PostMapping("/set-plan-start")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setPlanStart(principal: Principal, @RequestBody command: SetPlanStart) {
        service.setPlanStart(athlete(principal), command)
    }

    /** CMD-03 "Remove primary goal" → EVT-04 "Primary goal removed" → SVC-01 → CMD-04 → EVT-05 "Primary goal set". */
    @PostMapping("/remove-primary-goal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removePrimaryGoal(principal: Principal) {
        service.removePrimaryGoal(athlete(principal))
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Rejected commands from Feature-006 as Problem Details (400 with the reason in English in `detail`). */
@RestControllerAdvice
@Profile(Apps.ATHLETE)
class GoalsExceptionHandler {

    @ExceptionHandler(InvalidGoalException::class)
    fun badRequest(e: InvalidGoalException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
