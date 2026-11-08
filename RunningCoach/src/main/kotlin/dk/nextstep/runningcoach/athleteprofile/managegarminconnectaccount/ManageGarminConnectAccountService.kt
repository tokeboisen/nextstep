package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.garminconnect.GarminApiKey
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * CMD-02 "Set Garmin Connect API key" er afvist, fordi data ikke kan bruges. [message] er begrundelsen, som VIEW-01 "Athlete
 * Settings" viser atleten, og er derfor på engelsk. Den indeholder aldrig nøglen.
 */
class InvalidGarminConnectApiKeyException(message: String) : RuntimeException(message)

/**
 * Body til CMD-02 "Set Garmin Connect API key": nøglen fra Garmin Connect Web og den udløbsdato, atleten valgte der
 * (ISO-datoen YYYY-MM-DD). [toString] viser ikke nøglen.
 */
data class SetGarminConnectApiKey(val apiKey: String? = null, val expiry: String? = null) {
    override fun toString(): String = "SetGarminConnectApiKey(apiKey=***, expiry=$expiry)"
}

/** Publiceres, når EVT-02 "Garmin Connect API key updated" er gemt, så SVC-02 "Garmin Connect Service" kan reagere. */
data class GarminConnectApiKeyUpdatedRecorded(val athlete: Athlete, val event: GarminConnectApiKeyUpdated)

/** Kommandoen, som atleten udfører fra VIEW-01 "Athlete Settings". */
@Service
class ManageGarminConnectAccountService(
    private val settings: AthleteSettingsStore,
    private val apiKeys: GarminApiKeys,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-02 "Set Garmin Connect API key": AGG-02 Athlete Settings → EVT-02 "Garmin Connect API key updated" (US-01).
     * SVC-02 "Garmin Connect Service" reagerer på EVT-02 og tjekker nøglen hos Garmin (CMD-01 → EVT-01 eller EVT-03), og
     * SVC-03 forbinder den (CMD-03 → EVT-04).
     *
     * Nøglen gemmes krypteret og bruges først, når Garmin har accepteret den. Atleten taster udløbsdatoen med nøglen, fordi
     * Garmin ikke returnerer den. Inputvalidering: nøglen er synlige ASCII-tegn uden mellemrum (den sendes i en HTTP-header)
     * og højst 1024 tegn; udløbsdatoen er en dato, der ikke er passeret.
     */
    fun setGarminConnectApiKey(athlete: Athlete, command: SetGarminConnectApiKey, today: LocalDate = LocalDate.now(clock)) {
        val value = command.apiKey?.trim()?.takeIf { it.isNotEmpty() } ?: throw invalid("Enter the Garmin Connect API key.")
        if (value.length > MAX_KEY_LENGTH) throw invalid("The Garmin Connect API key is too long. Copy the key from Garmin Connect again.")
        if (!value.all { it in '!'..'~' }) {
            throw invalid("The Garmin Connect API key can only contain letters, digits and symbols, without spaces. Copy the key from Garmin Connect again.")
        }
        val expiry = command.expiry?.trim()?.let { try { LocalDate.parse(it) } catch (e: DateTimeParseException) { null } }
            ?: throw invalid("Enter the date the key expires, as you chose it on Garmin Connect.")
        if (expiry < today) throw invalid("The expiry date, ${ManageGoalsService.date(expiry)}, has passed. Create a new key on Garmin Connect.")

        val key = apiKeys.store(athlete, GarminApiKey(value))
        val event = GarminConnectApiKeyUpdated(key, expiry)
        try {
            settings.append(athlete, settings.load(athlete).version, GarminConnectApiKeyUpdated.TYPE, event)
        } catch (e: RuntimeException) {
            apiKeys.delete(key)
            throw e
        }
        publisher.publishEvent(GarminConnectApiKeyUpdatedRecorded(athlete, event))
    }

    private fun invalid(message: String) = InvalidGarminConnectApiKeyException(message)

    private companion object {
        const val MAX_KEY_LENGTH = 1024
    }
}
