package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.manageappsettings.ApiKeyCipher
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig
import java.time.Clock
import java.time.Instant
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

// Bounded context Coaching, use case "Set AI API key": ProducktOwner/contexts/coaching/features/Feature-017-set-ai-api-key.md

/** EVT-01 "AI API key set": only that a key was set and when – never the key. */
data class AiApiKeySet(val setAt: Instant) {
    companion object {
        const val TYPE = "AiApiKeySet"
    }
}

/** CMD-01 "Set AI API key" is rejected because the key cannot be used; [message] is in English and never contains the key. */
class InvalidAiApiKeyException(message: String) : RuntimeException(message)

/** Only the admin can see and change the AI settings (Feature-017). */
class AdminOnlyException : RuntimeException("Only the admin can change the AI settings.")

/**
 * AGG-01 "AI settings": NextStep's own OpenAI API key, encrypted in the table `ai_api_key` (V5) with the same AES-256-GCM
 * key as the Garmin keys, and the event stream `ai-settings:nextstep` with EVT-01. Until the admin has set a key, the key
 * from the server's configuration is used, if any.
 */
@Component
@Profile(Apps.COACH)
class AiApiKeyStore(
    private val cipher: ApiKeyCipher,
    private val jdbcClient: JdbcClient,
    private val eventStore: EventStore,
    private val clock: Clock,
    transactionManager: PlatformTransactionManager,
    @Value("\${runningcoach.ai.openai-api-key:}") private val configuredKey: String,
) {
    private val transactions = TransactionTemplate(transactionManager)

    /** The key the AI coach uses: the admin's, else the configured one; null without any. */
    fun key(): String? = storedKey() ?: configuredKey.takeIf { it.isNotBlank() }

    /** When the admin last set the key; null when the admin has not set one. */
    fun setAt(): Instant? = eventStore.lastEvent(STREAM)?.recordedAt

    fun configured(): Boolean = configuredKey.isNotBlank()

    /** CMD-01 "Set AI API key" → AGG-01 → EVT-01. */
    fun set(value: String) {
        val key = value.trim()
        if (key.isEmpty()) throw InvalidAiApiKeyException("Enter the OpenAI API key.")
        if (key.length > MAX_LENGTH) throw InvalidAiApiKeyException("The key is too long. Copy the key again.")
        if (!key.all { it in '!'..'~' }) throw InvalidAiApiKeyException("The key can only contain letters, digits and symbols, without spaces. Copy the key again.")
        val encrypted = cipher.encrypt(ASSOCIATED_DATA, key)
        val now = Instant.now(clock)
        transactions.executeWithoutResult {
            jdbcClient.sql("INSERT INTO ai_api_key (id, encrypted) VALUES (1, :encrypted) ON CONFLICT (id) DO UPDATE SET encrypted = EXCLUDED.encrypted")
                .param("encrypted", encrypted)
                .update()
        }
        eventStore.append(STREAM, eventStore.lastEvent(STREAM)?.version ?: 0L, listOf(NewEvent(AiApiKeySet.TYPE, AiApiKeySet(now))))
    }

    private fun storedKey(): String? =
        jdbcClient.sql("SELECT encrypted FROM ai_api_key WHERE id = 1").query(ByteArray::class.java).optional().orElse(null)
            ?.let { cipher.decrypt(ASSOCIATED_DATA, it) }

    private companion object {
        const val STREAM = "ai-settings:nextstep"
        const val ASSOCIATED_DATA = "openai-api-key:nextstep"
        const val MAX_LENGTH = 1024
    }
}

/** VIEW-01 "AI settings": whether a key is set, when, whether the server has one configured, and the model. Never the key. */
data class AiSettingsView(val keySet: Boolean, val setAt: Instant?, val configuredKey: Boolean, val model: String)

data class SetAiApiKey(val aiApiKey: String? = null)

/** VIEW-01 and CMD-01 in Coach's API, for the admin only. */
@RestController
@Profile(Apps.COACH)
class AiSettingsController(
    private val store: AiApiKeyStore,
    private val ai: FeedbackAi,
) {

    @GetMapping("/api/coach/admin/ai-settings")
    fun view(authentication: Authentication): AiSettingsView {
        requireAdmin(authentication)
        val setAt = store.setAt()
        return AiSettingsView(keySet = setAt != null, setAt = setAt, configuredKey = store.configured(), model = ai.model)
    }

    @PostMapping("/api/coach/admin/ai-settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setKey(authentication: Authentication, @RequestBody command: SetAiApiKey) {
        requireAdmin(authentication)
        store.set(command.aiApiKey.orEmpty())
    }

    private fun requireAdmin(authentication: Authentication) {
        if (authentication.authorities.none { it.authority == "ROLE_${StaticLoginConfig.ADMIN}" }) throw AdminOnlyException()
    }
}

@RestControllerAdvice
@Profile(Apps.COACH)
class AiSettingsExceptionHandler {

    @ExceptionHandler(InvalidAiApiKeyException::class)
    fun invalid(e: InvalidAiApiKeyException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)

    @ExceptionHandler(AdminOnlyException::class)
    fun forbidden(e: AdminOnlyException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
}
