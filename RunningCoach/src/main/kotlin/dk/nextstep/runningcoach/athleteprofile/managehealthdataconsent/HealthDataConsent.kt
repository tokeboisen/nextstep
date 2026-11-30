package dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.AthleteCreated
import dk.nextstep.runningcoach.usermanagement.Athletes
import dk.nextstep.runningcoach.usermanagement.Users
import java.security.Principal
import java.time.Clock
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import tools.jackson.databind.json.JsonMapper

// Bounded context Athlete Profile, use case "Manage health data consent":
// ProducktOwner/contexts/athlete-profile/features/Feature-016-manage-health-data-consent.md

/** EVT-01 "Health data consent set" (AGG-01 Athlete: Health data consent, Consent changed at), in the athlete's stream. */
data class HealthDataConsentSet(val consent: Boolean, val changedAt: Instant) {
    companion object {
        const val TYPE = "HealthDataConsentSet"
    }
}

/** The athlete's consent to health data and when it was last changed; [changedAt] is null when no choice has been made. */
data class HealthDataConsent(val consent: Boolean, val changedAt: Instant?)

/**
 * A command that processes health data is rejected while the health features are paused (Feature-016): "Give consent to
 * health data under Athlete Settings".
 */
class HealthDataConsentRequiredException : RuntimeException("Give consent to health data under Athlete Settings.")

/**
 * The athletes' consent to health data, read from the athlete's stream: the first choice in Feature-014 EVT-02 "Athlete
 * created" (Create user), then each EVT-01. Athlete and Coach both read it (Coach from the copies on the event river).
 * An athlete without a choice – e.g. one created before Feature-016 – has no consent, and the health features are paused.
 */
@Component
class HealthDataConsents(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun consent(username: String): HealthDataConsent =
        eventStore.readStream(Users.athleteStream(username)).fold(HealthDataConsent(false, null)) { current, event ->
            when (event.type) {
                AthleteCreated.TYPE -> jsonMapper.readValue(event.data, AthleteCreated::class.java).healthDataConsent
                    ?.let { HealthDataConsent(it, event.recordedAt) } ?: current
                HealthDataConsentSet.TYPE -> jsonMapper.readValue(event.data, HealthDataConsentSet::class.java)
                    .let { HealthDataConsent(it.consent, it.changedAt) }
                else -> current
            }
        }

    fun consented(athlete: Athlete): Boolean = consent(athlete.username).consent

    /** Throws [HealthDataConsentRequiredException] while the health features are paused for [athlete]. */
    fun require(athlete: Athlete) {
        if (!consented(athlete)) throw HealthDataConsentRequiredException()
    }

    /** CMD-01 "Set health data consent" → AGG-01 Athlete → EVT-01, on top of the athlete stream's version. */
    internal fun append(athlete: Athlete, event: HealthDataConsentSet) {
        val stream = Users.athleteStream(athlete.username)
        val version = eventStore.lastEvent(stream)?.version ?: 0L
        eventStore.append(stream, version, listOf(NewEvent(HealthDataConsentSet.TYPE, event)))
    }
}

/** Body for CMD-01 "Set health data consent". */
data class SetHealthDataConsent(val consent: Boolean? = null)

/** CMD-01 "Set health data consent" from VIEW-01 "Health data consent" (Athlete Settings). */
@Service
@Profile(Apps.ATHLETE)
class HealthDataConsentService(
    private val consents: HealthDataConsents,
    private val clock: Clock,
) {

    /** Records EVT-01 when the choice changes; the same choice again records nothing. */
    fun setConsent(athlete: Athlete, consent: Boolean) {
        val current = consents.consent(athlete.username)
        if (current.changedAt != null && current.consent == consent) return
        consents.append(athlete, HealthDataConsentSet(consent, Instant.now(clock)))
    }
}

/** VIEW-01 "Health data consent" and CMD-01 for the logged-in athlete. */
@RestController
@Profile(Apps.ATHLETE)
class HealthDataConsentController(
    private val athletes: Athletes,
    private val consents: HealthDataConsents,
    private val service: HealthDataConsentService,
) {

    @GetMapping("/api/health-data-consent")
    fun view(principal: Principal): HealthDataConsent = consents.consent(athlete(principal).username)

    @PostMapping("/api/health-data-consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setConsent(principal: Principal, @RequestBody command: SetHealthDataConsent) {
        service.setConsent(athlete(principal), command.consent ?: throw InvalidHealthDataConsentException())
    }

    private fun athlete(principal: Principal): Athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
}

class InvalidHealthDataConsentException : RuntimeException("Choose whether you consent to health data.")

/** While the health features are paused, the commands answer 409 with `code` = `HEALTH_DATA_CONSENT_REQUIRED`. */
@RestControllerAdvice
class HealthDataConsentExceptionHandler {

    @ExceptionHandler(HealthDataConsentRequiredException::class)
    fun paused(e: HealthDataConsentRequiredException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message).apply { setProperty("code", "HEALTH_DATA_CONSENT_REQUIRED") }

    @ExceptionHandler(InvalidHealthDataConsentException::class)
    fun invalid(e: InvalidHealthDataConsentException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
