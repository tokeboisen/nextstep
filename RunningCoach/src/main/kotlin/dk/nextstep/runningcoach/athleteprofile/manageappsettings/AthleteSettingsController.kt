package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.security.Principal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * What VIEW-01 "Athlete Settings" shows about Garmin Connect (AGG-03). The key is never shown again, so it is not included.
 *
 * [connected] is true when a key is connected (EVT-04), with its [expiry] and the time [connectedAt]. [expired] is
 * true when the expiry date has passed and Garmin Connect must be connected again. [failure] is the reason when Garmin
 * rejected the latest key the athlete set (EVT-03), and [failedAt] the time; a previously connected key is still used.
 * [checking] is true when the latest key has not yet been checked with Garmin.
 */
data class GarminConnectView(
    val connected: Boolean,
    val expiry: LocalDate?,
    val connectedAt: Instant?,
    val expired: Boolean,
    val failure: String?,
    val failedAt: Instant?,
    val checking: Boolean,
)

/** AGG-04 Coach feedback: [aiFeedback] and whether an AI API key has been set. The key is never shown again. */
data class CoachFeedbackView(val aiFeedback: Boolean, val aiApiKeySet: Boolean)

data class AthleteSettingsView(val today: LocalDate, val garminConnect: GarminConnectView, val coachFeedback: CoachFeedbackView)

@Service
class AthleteSettingsViews(private val settings: AthleteSettingsStore) {

    fun view(athlete: Athlete, today: LocalDate): AthleteSettingsView {
        val current = settings.load(athlete)
        val account = current.garminConnect
        val latest = current.apiKeys.lastOrNull()
        return AthleteSettingsView(
            today = today,
            garminConnect = GarminConnectView(
                connected = account != null,
                expiry = account?.expiry,
                connectedAt = account?.connected,
                expired = account != null && account.expiry < today,
                failure = latest?.failure,
                failedAt = latest?.failed,
                checking = latest != null && !latest.accepted && latest.failure == null,
            ),
            coachFeedback = CoachFeedbackView(current.coachFeedback.aiFeedback, current.coachFeedback.aiKey != null),
        )
    }
}

/**
 * VIEW-01 "Athlete Settings" and CMD-02 for the logged-in athlete. CMD-02 responds 204 No Content when EVT-02 has been
 * stored and Garmin has answered (EVT-01 and EVT-04 or EVT-03); VIEW-01 then shows whether the key was connected. Invalid
 * data gives 400 with the reason in English in `detail`.
 *
 * `date` is today's date for the athlete, as in the training plan (the web app sends it, also when ?date=YYYY-MM-DD
 * replaces it); without `date` the server's date is used. It decides whether the expiry date has passed.
 */
@RestController
@RequestMapping("/api/athlete-settings")
class AthleteSettingsController(
    private val athletes: Athletes,
    private val service: ManageGarminConnectAccountService,
    private val coachFeedback: CoachFeedbackSettingsService,
    private val views: AthleteSettingsViews,
    private val clock: Clock,
) {

    /** VIEW-01 "Athlete Settings". */
    @GetMapping
    fun view(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): AthleteSettingsView =
        views.view(athlete(principal), date ?: LocalDate.now(clock))

    /** CMD-02 "Set Garmin Connect API key" → EVT-02 → SVC-02 → CMD-01 → EXT-01 → EVT-01 → SVC-03 → CMD-03 → EVT-04, or EVT-03. */
    @PostMapping("/set-garmin-connect-api-key")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setGarminConnectApiKey(
        principal: Principal,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
        @RequestBody command: SetGarminConnectApiKey,
    ) {
        service.setGarminConnectApiKey(athlete(principal), command, date ?: LocalDate.now(clock))
    }

    /** CMD-04 "Set coach feedback" → EVT-05 "Coach feedback set". */
    @PostMapping("/set-coach-feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setCoachFeedback(principal: Principal, @RequestBody command: SetCoachFeedback) {
        coachFeedback.setCoachFeedback(athlete(principal), command)
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Rejected commands from Feature-008 as Problem Details (400 with the reason in English in `detail`). */
@RestControllerAdvice
class AthleteSettingsExceptionHandler {

    @ExceptionHandler(InvalidGarminConnectApiKeyException::class)
    fun badRequest(e: InvalidGarminConnectApiKeyException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(InvalidCoachFeedbackException::class)
    fun badRequest(e: InvalidCoachFeedbackException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
