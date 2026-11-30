package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.garminconnect.GarminApiKey
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * CMD-02 "Set Garmin Connect API key" is rejected because the data cannot be used. [message] is the reason that VIEW-01
 * "Athlete Settings" shows the athlete, and is therefore in English. It never contains the key.
 */
class InvalidGarminConnectApiKeyException(message: String) : RuntimeException(message)

/**
 * Body for CMD-02 "Set Garmin Connect API key": the key from Garmin Connect Web and the expiry date the athlete chose there
 * (the ISO date YYYY-MM-DD). [toString] does not show the key.
 */
data class SetGarminConnectApiKey(val apiKey: String? = null, val expiry: String? = null) {
    override fun toString(): String = "SetGarminConnectApiKey(apiKey=***, expiry=$expiry)"
}

/** Published when EVT-02 "Garmin Connect API key updated" has been stored, so SVC-02 "Garmin Connect Service" can react. */
data class GarminConnectApiKeyUpdatedRecorded(val athlete: Athlete, val event: GarminConnectApiKeyUpdated)

/** The command the athlete performs from VIEW-01 "Athlete Settings". */
@Service
@Profile(Apps.ATHLETE)
class ManageGarminConnectAccountService(
    private val settings: AthleteSettingsStore,
    private val apiKeys: GarminApiKeys,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-02 "Set Garmin Connect API key": AGG-02 Athlete Settings → EVT-02 "Garmin Connect API key updated" (US-01).
     * SVC-02 "Garmin Connect Service" reacts to EVT-02 and checks the key with Garmin (CMD-01 → EVT-01 or EVT-03), and
     * SVC-03 connects it (CMD-03 → EVT-04).
     *
     * The key is stored encrypted and only used once Garmin has accepted it. The athlete enters the expiry date with the key,
     * because Garmin does not return it. Input validation: the key is visible ASCII characters without spaces (it is sent in
     * an HTTP header) and at most 1024 characters; the expiry date is a date that has not passed.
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
