package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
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

class AthleteNotFoundException(username: String) : RuntimeException("The athlete '$username' does not exist")

/**
 * VIEW-01 "Athlete running profile" and its commands for the logged-in athlete. VIEW-01 only performs the commands
 * whose data has changed; each command responds 204 No Content or 400 with the reason in `detail`.
 */
@RestController
@Profile(Apps.ATHLETE)
@RequestMapping("/api/athlete-running-profile")
class AthleteRunningProfileController(
    private val athletes: Athletes,
    private val service: ManageRunningProfileService,
    private val views: AthleteRunningProfileViews,
) {

    @GetMapping
    fun view(principal: Principal): AthleteRunningProfileView = views.view(athlete(principal))

    /** CMD-01 "Set LT HR and LT Pace" → EVT-02 "LT updated" → SVC-01 → CMD-04 → EVT-05. */
    @PostMapping("/set-lt-hr-and-lt-pace")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setLtHrAndLtPace(principal: Principal, @RequestBody command: SetLtHrAndLtPace) {
        service.setLtHrAndLtPace(athlete(principal), command)
    }

    /** CMD-02 "Set current weekly distance" → EVT-03 "Weekly distance set". */
    @PostMapping("/set-current-weekly-distance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setCurrentWeeklyDistance(principal: Principal, @RequestBody command: SetCurrentWeeklyDistance) {
        service.setCurrentWeeklyDistance(athlete(principal), command)
    }

    /** CMD-03 "Set available days" → EVT-04 "Available days set". */
    @PostMapping("/set-available-days")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setAvailableDays(principal: Principal, @RequestBody command: SetAvailableDays) {
        service.setAvailableDays(athlete(principal), command)
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Errors from Feature-002's commands and view as Problem Details. */
@RestControllerAdvice
@Profile(Apps.ATHLETE)
class AthleteRunningProfileExceptionHandler {

    @ExceptionHandler(InvalidRunningProfileException::class)
    fun badRequest(e: InvalidRunningProfileException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(AthleteNotFoundException::class)
    fun notFound(e: AthleteNotFoundException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message)
}
