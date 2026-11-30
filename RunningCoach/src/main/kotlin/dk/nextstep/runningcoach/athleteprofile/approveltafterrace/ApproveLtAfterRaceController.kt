package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import java.time.Clock
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * VIEW-01 "Race result" and VIEW-02 "LT proposal" and their commands for the logged-in athlete. Each command
 * responds 204 No Content or 400 with the reason in `detail`.
 *
 * `date` is today's date for the athlete, as in the training plan (the web app sends it, also when ?date=YYYY-MM-DD
 * replaces it); without `date` the server's date is used. It decides which races have been run (VIEW-01, CMD-01) and
 * which threshold workouts are from the last weeks (VIEW-02).
 */
@RestController
@Profile(Apps.ATHLETE)
class ApproveLtAfterRaceController(
    private val athletes: Athletes,
    private val service: ApproveLtAfterRaceService,
    private val raceResultViews: RaceResultViews,
    private val ltProposalViews: LtProposalViews,
    private val clock: Clock,
) {

    /** VIEW-01 "Race result". */
    @GetMapping("/api/race-results")
    fun raceResults(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): RaceResultsView =
        raceResultViews.view(athlete(principal), date ?: LocalDate.now(clock))

    /** CMD-01 "Record race result" → EVT-01 "Race result recorded" → SVC-01 "LT estimator" → CMD-02 → EVT-02 "LT proposed". */
    @PostMapping("/api/race-results/record-race-result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun recordRaceResult(
        principal: Principal,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
        @RequestBody command: RecordRaceResult,
    ) {
        service.recordRaceResult(athlete(principal), command, date ?: LocalDate.now(clock))
    }

    /** VIEW-02 "LT proposal", which EVT-02 "LT proposed" leads to. */
    @GetMapping("/api/lt-proposal")
    fun ltProposal(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): LtProposalView =
        ltProposalViews.view(athlete(principal), date ?: LocalDate.now(clock))

    /** CMD-03 "Approve LT" → EVT-03 "LT approved" → Feature-002 EVT-07 → Feature-002 SVC-01 → CMD-04 → EVT-05. */
    @PostMapping("/api/lt-proposal/approve-lt")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun approveLt(principal: Principal) {
        service.approveLt(athlete(principal))
    }

    /** CMD-04 "Reject LT" → EVT-04 "LT rejected". */
    @PostMapping("/api/lt-proposal/reject-lt")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun rejectLt(principal: Principal) {
        service.rejectLt(athlete(principal))
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Rejected commands from Feature-007 as Problem Details (400 with the reason in English in `detail`). */
@RestControllerAdvice
@Profile(Apps.ATHLETE)
class ApproveLtAfterRaceExceptionHandler {

    @ExceptionHandler(InvalidRaceResultException::class)
    fun invalidRaceResult(e: InvalidRaceResultException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(InvalidLtProposalException::class)
    fun invalidLtProposal(e: InvalidLtProposalException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
