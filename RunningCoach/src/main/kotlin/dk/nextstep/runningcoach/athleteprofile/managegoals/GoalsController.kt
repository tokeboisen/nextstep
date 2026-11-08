package dk.nextstep.runningcoach.athleteprofile.managegoals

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
 * VIEW-01 "Goals" og dens kommandoer for den atlet, der er logget ind. VIEW-01 udfører kun de kommandoer, hvis data
 * er ændret; hver kommando svarer 204 No Content eller 400 med begrundelsen i `detail`.
 */
@RestController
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

    /** CMD-03 "Remove primary goal" → EVT-04 "Primary goal removed" → SVC-01 → CMD-04 → EVT-05 "Primary goal set". */
    @PostMapping("/remove-primary-goal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removePrimaryGoal(principal: Principal) {
        service.removePrimaryGoal(athlete(principal))
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Afviste kommandoer fra Feature-006 som Problem Details (400 med begrundelsen på engelsk i `detail`). */
@RestControllerAdvice
class GoalsExceptionHandler {

    @ExceptionHandler(InvalidGoalException::class)
    fun badRequest(e: InvalidGoalException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
