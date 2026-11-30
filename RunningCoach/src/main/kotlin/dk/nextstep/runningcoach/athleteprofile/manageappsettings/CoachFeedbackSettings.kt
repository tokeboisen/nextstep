package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.EventsAppended
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.UserCreated
import dk.nextstep.runningcoach.usermanagement.Users
import java.security.Principal
import java.time.Instant
import java.util.UUID
import org.springframework.context.annotation.Profile
import org.springframework.context.event.EventListener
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

// Bounded context Coaching, use case "Manage coach feedback settings":
// ProducktOwner/contexts/coaching/features/Feature-015-manage-coach-feedback-settings.md

/**
 * EVT-01 "Coach feedback set" (AGG-01 Coach feedback settings: AI feedback and Consent changed at – the event's time).
 * [aiKey] is only in events from before version 2, when the athlete had an own AI API key; it is no longer used.
 */
data class CoachFeedbackSet(val aiFeedback: Boolean, val aiKey: UUID? = null) {
    companion object {
        const val TYPE = "CoachFeedbackSet"
    }
}

/** AGG-01 "Coach feedback settings": the athlete's consent to coach feedback written with AI, and when it changed. */
data class CoachFeedbackSettings(val aiFeedback: Boolean, val changedAt: Instant?) {
    companion object {
        /** AI feedback is a consent: off until the athlete turns it on. */
        val DEFAULT = CoachFeedbackSettings(aiFeedback = false, changedAt = null)
    }
}

/** CMD-01 "Set coach feedback" is rejected because the data cannot be used; [message] is in English. */
class InvalidCoachFeedbackException(message: String) : RuntimeException(message)

/** Body for CMD-01 "Set coach feedback". */
data class SetCoachFeedback(val aiFeedback: Boolean? = null)

/** AGG-01 rebuilt from Coach's stream `coach-settings:<username>`, with the stream's version. */
data class StoredCoachFeedbackSettings(val version: Long, val settings: CoachFeedbackSettings)

/** The coach feedback settings in Coach's event store, one stream per athlete (by username). */
@Component
@Profile(Apps.COACH)
class CoachFeedbackSettingsStore(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(username: String): StoredCoachFeedbackSettings =
        eventStore.readStream(streamId(username)).fold(StoredCoachFeedbackSettings(0L, CoachFeedbackSettings.DEFAULT)) { stored, event ->
            when (event.type) {
                CoachFeedbackSet.TYPE -> jsonMapper.readValue(event.data, CoachFeedbackSet::class.java).let {
                    StoredCoachFeedbackSettings(event.version, CoachFeedbackSettings(it.aiFeedback, event.recordedAt))
                }
                else -> stored.copy(version = event.version)
            }
        }

    fun append(username: String, expectedVersion: Long, event: CoachFeedbackSet) {
        eventStore.append(streamId(username), expectedVersion, listOf(NewEvent(CoachFeedbackSet.TYPE, event)))
    }

    companion object {
        fun streamId(username: String) = "coach-settings:${Users.normalize(username)}"
    }
}

/** CMD-01 "Set coach feedback" from VIEW-01 "Coach feedback settings" or SVC-01 "Consent at sign-up", and the setting Feature-012 reads. */
@Service
@Profile(Apps.COACH)
class CoachFeedbackSettingsService(
    private val store: CoachFeedbackSettingsStore,
    private val consents: HealthDataConsents,
) {

    /** The athlete's coach feedback settings (AGG-01). */
    fun settings(username: String): CoachFeedbackSettings = store.load(username).settings

    /** AI feedback has effect only with the consent to health data too (Feature-016). */
    fun aiFeedback(username: String): Boolean = settings(username).aiFeedback && consents.consent(username).consent

    /** CMD-01 "Set coach feedback" → AGG-01 → EVT-01; the same choice again records nothing. */
    fun setCoachFeedback(username: String, command: SetCoachFeedback) {
        val aiFeedback = command.aiFeedback ?: throw InvalidCoachFeedbackException("Choose coach feedback with or without AI.")
        val current = store.load(username)
        if (current.settings.changedAt != null && current.settings.aiFeedback == aiFeedback) return
        store.append(username, current.version, CoachFeedbackSet(aiFeedback))
    }
}

/**
 * SVC-01 "Consent at sign-up": reacts to the stimulus EVT-02 "User created" (Create user) from the event river and performs
 * CMD-01 with AI feedback on when the user chose "Get coach feedback with AI"; without it nothing is recorded.
 */
@Component
@Profile(Apps.COACH)
class ConsentAtSignUp(
    private val service: CoachFeedbackSettingsService,
    private val jsonMapper: JsonMapper,
) {

    @EventListener
    fun onEventsAppended(appended: EventsAppended) {
        if (appended.category != "user") return
        appended.events.filter { it.type == UserCreated.TYPE }.forEach { event ->
            val user = jsonMapper.readTree(event.data)
            if (user.path("aiCoachFeedback").asBoolean(false)) {
                service.setCoachFeedback(user.path("username").asString(), SetCoachFeedback(aiFeedback = true))
            }
        }
    }
}

/** VIEW-01 "Coach feedback settings": [aiFeedback] is the consent; [healthDataPaused] is true without consent to health data. */
data class CoachFeedbackView(val aiFeedback: Boolean, val healthDataPaused: Boolean)

/** VIEW-01 "Coach feedback settings" and CMD-01 for the logged-in athlete, in the Coach app's API. */
@RestController
@Profile(Apps.COACH)
class CoachFeedbackSettingsController(
    private val service: CoachFeedbackSettingsService,
    private val consents: HealthDataConsents,
) {

    @GetMapping("/api/coach/settings")
    fun view(principal: Principal): CoachFeedbackView =
        CoachFeedbackView(service.settings(principal.name).aiFeedback, healthDataPaused = !consents.consent(principal.name).consent)

    /** CMD-01 "Set coach feedback" → EVT-01 "Coach feedback set"; invalid data gives 400 with the reason in `detail`. */
    @PostMapping("/api/coach/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setCoachFeedback(principal: Principal, @RequestBody command: SetCoachFeedback) {
        service.setCoachFeedback(principal.name, command)
    }
}

@RestControllerAdvice
@Profile(Apps.COACH)
class CoachFeedbackSettingsExceptionHandler {

    @ExceptionHandler(InvalidCoachFeedbackException::class)
    fun badRequest(e: InvalidCoachFeedbackException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
