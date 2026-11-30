package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.garminconnect.GarminApiKey
import dk.nextstep.runningcoach.garminconnect.GarminConnect
import dk.nextstep.runningcoach.garminconnect.GarminKeyRejectedException
import dk.nextstep.runningcoach.garminconnect.GarminUnavailableException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

/** Published when EVT-01 "Garmin Connected" has been stored, so SVC-03 "Garmin Connect Service" can react. */
data class GarminConnectedRecorded(val athlete: Athlete, val event: GarminConnected)

/**
 * SVC-02 and SVC-03 "Garmin Connect Service" (same concept: "Manages Garmin Connect communication Anti corruption layer").
 * The actual communication with Garmin lives in the anti-corruption layer [GarminConnect]; here are the policies:
 *
 * - SVC-02 reacts to EVT-02 "Garmin Connect API key updated" and performs CMD-01 "Get userprofile/settings" in EXT-01
 *   "Garmin Connect" → EVT-01 "Garmin Connected" or EVT-03 "Garmin connection failed".
 * - SVC-03 reacts to EVT-01 and performs CMD-03 "Update Athlete settings" → AGG-03 → EVT-04 "Garmin Connect account
 *   connected".
 */
@Service
@Profile(Apps.ATHLETE)
class GarminConnectService(
    private val settings: AthleteSettingsStore,
    private val apiKeys: GarminApiKeys,
    private val garminConnect: GarminConnect,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /** EVT-02 "Garmin Connect API key updated" → SVC-02 → CMD-01. */
    @EventListener
    fun on(recorded: GarminConnectApiKeyUpdatedRecorded) {
        getUserprofileSettings(recorded.athlete, recorded.event.key)
    }

    /** EVT-01 "Garmin Connected" → SVC-03 → CMD-03. */
    @EventListener
    fun on(recorded: GarminConnectedRecorded) {
        updateAthleteSettings(recorded.athlete, recorded.event.key)
    }

    /**
     * CMD-01 "Get userprofile/settings" in EXT-01 "Garmin Connect": "Used to verify that the connection works". If Garmin
     * accepts the key, EVT-01 "Garmin Connected" is stored. Otherwise the key is discarded, and EVT-03 "Garmin connection
     * failed" is stored with the reason VIEW-01 shows (the rule "If Garmin rejects it (EVT-03), the key is discarded, and
     * VIEW-01 shows why"). If Garmin cannot be reached, the key cannot be checked, and that also gives EVT-03.
     */
    fun getUserprofileSettings(athlete: Athlete, key: UUID) {
        val apiKey = apiKeys.load(athlete, key)
        val failure = when {
            apiKey == null -> KEY_UNREADABLE
            else -> try {
                garminConnect.getUserProfileSettings(apiKey)
                null
            } catch (e: GarminKeyRejectedException) {
                REJECTED
            } catch (e: GarminUnavailableException) {
                log.warn("Garmin Connect could not check the key for {}: {}", athlete.username, e.message)
                UNAVAILABLE
            } catch (e: RuntimeException) {
                log.warn("Garmin Connect could not check the key for {}: {}", athlete.username, e.javaClass.name)
                UNAVAILABLE
            }
        }
        if (failure == null) {
            val event = GarminConnected(key)
            append(athlete, GarminConnected.TYPE) { event }
            publisher.publishEvent(GarminConnectedRecorded(athlete, event))
        } else {
            // The key is discarded before EVT-03 is stored, so a rejected key is never left behind.
            apiKeys.delete(key)
            append(athlete, GarminConnectionFailed.TYPE) { GarminConnectionFailed(key, failure) }
        }
    }

    /**
     * CMD-03 "Update Athlete settings": AGG-03 Athlete Settings → EVT-04 "Garmin Connect account connected" with the key, its
     * expiry date from EVT-02 and the time. The key replaces a previously connected key, which is therefore discarded.
     */
    fun updateAthleteSettings(athlete: Athlete, key: UUID) {
        var replaced: UUID? = null
        append(athlete, GarminConnectAccountConnected.TYPE) { current ->
            val apiKey = checkNotNull(current.apiKey(key)) { "EVT-01 refers to a key that has an EVT-02" }
            replaced = current.garminConnect?.key?.takeIf { it != key }
            GarminConnectAccountConnected(key, apiKey.expiry, clock.instant())
        }
        replaced?.let(apiKeys::delete)
    }

    /** Stores the event from [event] on top of the current version; if someone else writes at the same time, the stream is read again. */
    private fun append(athlete: Athlete, type: String, event: (AthleteSettings) -> Any) {
        repeat(ATTEMPTS) { attempt ->
            val current = settings.load(athlete)
            try {
                settings.append(athlete, current.version, type, event(current))
                return
            } catch (e: WrongExpectedVersionException) {
                if (attempt == ATTEMPTS - 1) throw e
            }
        }
    }

    private companion object {
        const val ATTEMPTS = 3

        const val REJECTED = "Garmin Connect rejected the key. Check that you copied the whole key and that it has not " +
            "expired or been deleted on Garmin Connect, and enter it again."
        const val UNAVAILABLE = "Garmin Connect could not be reached, so the key could not be checked. Enter it again later."
        const val KEY_UNREADABLE = "The key could not be read. Enter it again."

        val log = LoggerFactory.getLogger(GarminConnectService::class.java)
    }
}

/**
 * The athlete's connected Garmin Connect account, which Feature-004 "Complete workout" uses for EXT-01 (CMD-03 and the
 * Garmin list). The rule "The key is only used after Garmin Connect has accepted it (EVT-01)": only the key from EVT-04 is used.
 */
@Component
@Profile(Apps.ATHLETE)
class GarminConnectAccounts(
    private val settings: AthleteSettingsStore,
    private val apiKeys: GarminApiKeys,
) {

    /**
     * The key for Garmin Connect for [athlete], or null when Garmin Connect is not connected, when the key has expired on
     * [today] (the expiry date the athlete entered), or when the key cannot be read. Then Feature-004 shows "Connect Garmin again".
     */
    fun connectedKey(athlete: Athlete, today: LocalDate): GarminApiKey? {
        val account = settings.load(athlete).garminConnect ?: return null
        if (account.expiry < today) return null
        return apiKeys.load(athlete, account.key)
    }
}
