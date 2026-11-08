package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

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
 * VIEW-01 "Race result" og VIEW-02 "LT proposal" og deres kommandoer for den atlet, der er logget ind. Hver kommando
 * svarer 204 No Content eller 400 med begrundelsen i `detail`.
 *
 * `date` er dagens dato hos atleten, som i training planen (web-appen sender den, også når ?date=YYYY-MM-DD erstatter
 * den); uden `date` bruges serverens dato. Den afgør, hvilke løb der er løbet (VIEW-01, CMD-01), og hvilke
 * threshold-workouts der er fra de seneste uger (VIEW-02).
 */
@RestController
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

    /** VIEW-02 "LT proposal", som EVT-02 "LT proposed" fører til. */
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

/** Afviste kommandoer fra Feature-007 som Problem Details (400 med begrundelsen på engelsk i `detail`). */
@RestControllerAdvice
class ApproveLtAfterRaceExceptionHandler {

    @ExceptionHandler(InvalidRaceResultException::class)
    fun invalidRaceResult(e: InvalidRaceResultException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(InvalidLtProposalException::class)
    fun invalidLtProposal(e: InvalidLtProposalException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
