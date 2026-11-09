package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import dk.nextstep.runningcoach.usermanagement.Athlete
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

// Bounded context Athlete Profile, use case "Manage app settings": ProducktOwner/contexts/athlete-profile/features/Feature-008-manage-app-settings.md

/**
 * EVT-05 "Coach feedback set" (AGG-04 Athlete Settings: Coach feedback › AI feedback and AI API key). [aiKey] refers to
 * the encrypted AI API key in `ai_api_keys` ([AiApiKeys]); it is the previous key when the athlete did not enter a new one,
 * and null when no key has been set. The event never contains the key.
 */
data class CoachFeedbackSet(val aiFeedback: Boolean, val aiKey: UUID?) {
    companion object {
        const val TYPE = "CoachFeedbackSet"
    }
}

/** AGG-04's field Coach feedback: whether the feedback is written with AI, and the AI API key's row. */
data class CoachFeedbackSettings(val aiFeedback: Boolean, val aiKey: UUID?) {
    companion object {
        /** Coach feedback is without AI until the athlete chooses AI. */
        val DEFAULT = CoachFeedbackSettings(aiFeedback = false, aiKey = null)
    }
}

/**
 * CMD-04 "Set coach feedback" is rejected because the data cannot be used. [message] is the reason VIEW-01 "Athlete
 * Settings" shows, in English. It never contains the key.
 */
class InvalidCoachFeedbackException(message: String) : RuntimeException(message)

/** Body for CMD-04 "Set coach feedback": [aiApiKey] is only given when the athlete enters a new key. [toString] hides it. */
data class SetCoachFeedback(val aiFeedback: Boolean? = null, val aiApiKey: String? = null) {
    override fun toString(): String = "SetCoachFeedback(aiFeedback=$aiFeedback, aiApiKey=${if (aiApiKey == null) null else "***"})"
}

/** The athlete's AI API keys in the table `ai_api_keys` (V3__ai_api_keys.sql), encrypted by [ApiKeyCipher]. */
@Component
class AiApiKeys(
    private val cipher: ApiKeyCipher,
    private val jdbcClient: JdbcClient,
) {

    fun store(athlete: Athlete, key: String): UUID {
        val id = UUID.randomUUID()
        jdbcClient.sql("INSERT INTO ai_api_keys (id, username, encrypted) VALUES (:id, :username, :encrypted)")
            .param("id", id)
            .param("username", athlete.username)
            .param("encrypted", cipher.encrypt(associatedData(id, athlete), key))
            .update()
        return id
    }

    /** The key with [id] for [athlete], or null if it is gone or cannot be decrypted. */
    fun load(athlete: Athlete, id: UUID): String? {
        val encrypted = jdbcClient.sql("SELECT encrypted FROM ai_api_keys WHERE id = :id AND username = :username")
            .param("id", id)
            .param("username", athlete.username)
            .query(ByteArray::class.java)
            .optional()
            .orElse(null) ?: return null
        return cipher.decrypt(associatedData(id, athlete), encrypted)
    }

    fun delete(id: UUID) {
        jdbcClient.sql("DELETE FROM ai_api_keys WHERE id = :id").param("id", id).update()
    }

    private fun associatedData(id: UUID, athlete: Athlete) = "ai-api-key:$id:${athlete.username}"
}

/** CMD-04 "Set coach feedback" from VIEW-01 "Athlete Settings", and the setting Feature-012 reads. */
@Service
class CoachFeedbackSettingsService(
    private val settings: AthleteSettingsStore,
    private val aiApiKeys: AiApiKeys,
) {

    /** The athlete's coach feedback setting (AGG-04). */
    fun settings(athlete: Athlete): CoachFeedbackSettings = settings.load(athlete).coachFeedback

    /** The athlete's AI API key when AI feedback is chosen, otherwise null. */
    fun aiApiKey(athlete: Athlete): String? =
        settings(athlete).takeIf { it.aiFeedback }?.aiKey?.let { aiApiKeys.load(athlete, it) }

    /**
     * CMD-04 "Set coach feedback": AGG-04 Athlete Settings → EVT-05 "Coach feedback set" (US-02). AI feedback requires an AI
     * API key – a new one in the command or one set before. A new key replaces the old one; when the athlete chooses without
     * AI, the key is kept. The key is visible ASCII characters without spaces and at most 1024 characters.
     */
    fun setCoachFeedback(athlete: Athlete, command: SetCoachFeedback) {
        val aiFeedback = command.aiFeedback ?: throw invalid("Choose coach feedback with or without AI.")
        val value = command.aiApiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (value != null) {
            if (value.length > MAX_KEY_LENGTH) throw invalid("The AI API key is too long. Copy the key again.")
            if (!value.all { it in '!'..'~' }) throw invalid("The AI API key can only contain letters, digits and symbols, without spaces. Copy the key again.")
        }
        val current = settings.load(athlete)
        val previous = current.coachFeedback.aiKey
        if (aiFeedback && value == null && previous == null) throw invalid("AI feedback requires an AI API key. Enter the key, or choose coach feedback without AI.")

        val key = value?.let { aiApiKeys.store(athlete, it) } ?: previous
        try {
            settings.append(athlete, current.version, CoachFeedbackSet.TYPE, CoachFeedbackSet(aiFeedback, key))
        } catch (e: RuntimeException) {
            if (value != null && key != null) aiApiKeys.delete(key)
            throw e
        }
        if (value != null && previous != null) aiApiKeys.delete(previous)
    }

    private fun invalid(message: String) = InvalidCoachFeedbackException(message)

    private companion object {
        const val MAX_KEY_LENGTH = 1024
    }
}
