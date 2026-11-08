package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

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
 * Det, VIEW-01 "Athlete Settings" viser om Garmin Connect. Nøglen vises aldrig igen, så den er ikke med.
 *
 * [connected] er true, når en nøgle er forbundet (EVT-04), med dens [expiry] og tidspunktet [connectedAt]. [expired] er
 * true, når udløbsdatoen er passeret, og Garmin Connect skal forbindes igen. [failure] er begrundelsen, når Garmin afviste
 * den seneste nøgle, atleten satte (EVT-03), og [failedAt] tidspunktet; en tidligere forbundet nøgle bruges stadig.
 * [checking] er true, når den seneste nøgle endnu ikke er tjekket hos Garmin.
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

data class AthleteSettingsView(val today: LocalDate, val garminConnect: GarminConnectView)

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
        )
    }
}

/**
 * VIEW-01 "Athlete Settings" og CMD-02 for den atlet, der er logget ind. CMD-02 svarer 204 No Content, når EVT-02 er gemt,
 * og Garmin har svaret (EVT-01 og EVT-04 eller EVT-03); VIEW-01 viser derefter, om nøglen blev forbundet. Forkerte data
 * giver 400 med begrundelsen på engelsk i `detail`.
 *
 * `date` er dagens dato hos atleten, som i training planen (web-appen sender den, også når ?date=YYYY-MM-DD erstatter
 * den); uden `date` bruges serverens dato. Den afgør, om udløbsdatoen er passeret.
 */
@RestController
@RequestMapping("/api/athlete-settings")
class AthleteSettingsController(
    private val athletes: Athletes,
    private val service: ManageGarminConnectAccountService,
    private val views: AthleteSettingsViews,
    private val clock: Clock,
) {

    /** VIEW-01 "Athlete Settings". */
    @GetMapping
    fun view(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): AthleteSettingsView =
        views.view(athlete(principal), date ?: LocalDate.now(clock))

    /** CMD-02 "Set Garmin Connect API key" → EVT-02 → SVC-02 → CMD-01 → EXT-01 → EVT-01 → SVC-03 → CMD-03 → EVT-04, eller EVT-03. */
    @PostMapping("/set-garmin-connect-api-key")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setGarminConnectApiKey(
        principal: Principal,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
        @RequestBody command: SetGarminConnectApiKey,
    ) {
        service.setGarminConnectApiKey(athlete(principal), command, date ?: LocalDate.now(clock))
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

/** Afviste kommandoer fra Feature-008 som Problem Details (400 med begrundelsen på engelsk i `detail`). */
@RestControllerAdvice
class AthleteSettingsExceptionHandler {

    @ExceptionHandler(InvalidGarminConnectApiKeyException::class)
    fun badRequest(e: InvalidGarminConnectApiKeyException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
