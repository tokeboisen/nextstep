package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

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

/** Publiceres, når EVT-01 "Garmin Connected" er gemt, så SVC-03 "Garmin Connect Service" kan reagere. */
data class GarminConnectedRecorded(val athlete: Athlete, val event: GarminConnected)

/**
 * SVC-02 og SVC-03 "Garmin Connect Service" (samme concept: "Manages Garmin Connect communication Anti corruption layer").
 * Selve kommunikationen med Garmin ligger i anti-corruption layer'et [GarminConnect]; her er policy'erne:
 *
 * - SVC-02 reagerer på EVT-02 "Garmin Connect API key updated" og udfører CMD-01 "Get userprofile/settings" i EXT-01
 *   "Garmin Connect" → EVT-01 "Garmin Connected" eller EVT-03 "Garmin connection failed".
 * - SVC-03 reagerer på EVT-01 og udfører CMD-03 "Update Athlete settings" → AGG-03 → EVT-04 "Garmin Connect account
 *   connected".
 */
@Service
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
     * CMD-01 "Get userprofile/settings" i EXT-01 "Garmin Connect": "Used to verify that the connection works". Accepterer
     * Garmin nøglen, gemmes EVT-01 "Garmin Connected". Ellers kasseres nøglen, og EVT-03 "Garmin connection failed" gemmes
     * med begrundelsen, som VIEW-01 viser (reglen "If Garmin rejects it (EVT-03), the key is discarded, and VIEW-01 shows
     * why"). Kan Garmin ikke nås, kan nøglen ikke tjekkes, og det giver også EVT-03.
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
                log.warn("Garmin Connect kunne ikke tjekke nøglen for {}: {}", athlete.username, e.message)
                UNAVAILABLE
            } catch (e: RuntimeException) {
                log.warn("Garmin Connect kunne ikke tjekke nøglen for {}: {}", athlete.username, e.javaClass.name)
                UNAVAILABLE
            }
        }
        if (failure == null) {
            val event = GarminConnected(key)
            append(athlete, GarminConnected.TYPE) { event }
            publisher.publishEvent(GarminConnectedRecorded(athlete, event))
        } else {
            // Nøglen kasseres, før EVT-03 gemmes, så en afvist nøgle aldrig bliver liggende.
            apiKeys.delete(key)
            append(athlete, GarminConnectionFailed.TYPE) { GarminConnectionFailed(key, failure) }
        }
    }

    /**
     * CMD-03 "Update Athlete settings": AGG-03 Athlete Settings → EVT-04 "Garmin Connect account connected" med nøglen, dens
     * udløbsdato fra EVT-02 og tidspunktet. Nøglen afløser en tidligere forbundet nøgle, som derfor kasseres.
     */
    fun updateAthleteSettings(athlete: Athlete, key: UUID) {
        var replaced: UUID? = null
        append(athlete, GarminConnectAccountConnected.TYPE) { current ->
            val apiKey = checkNotNull(current.apiKey(key)) { "EVT-01 henviser til en nøgle, der har et EVT-02" }
            replaced = current.garminConnect?.key?.takeIf { it != key }
            GarminConnectAccountConnected(key, apiKey.expiry, clock.instant())
        }
        replaced?.let(apiKeys::delete)
    }

    /** Gemmer eventet fra [event] oven på den aktuelle version; skriver en anden samtidig, læses streamen igen. */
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
 * Atletens forbundne Garmin Connect-konto, som Feature-004 "Complete workout" bruger til EXT-01 (CMD-03 og Garmin-listen).
 * Reglen "The key is only used after Garmin Connect has accepted it (EVT-01)": kun nøglen fra EVT-04 bruges.
 */
@Component
class GarminConnectAccounts(
    private val settings: AthleteSettingsStore,
    private val apiKeys: GarminApiKeys,
) {

    /**
     * Nøglen til Garmin Connect for [athlete], eller null, når Garmin Connect ikke er forbundet, når nøglen er udløbet på
     * [today] (udløbsdatoen, atleten tastede), eller når nøglen ikke kan læses. Så viser Feature-004 "Connect Garmin again".
     */
    fun connectedKey(athlete: Athlete, today: LocalDate): GarminApiKey? {
        val account = settings.load(athlete).garminConnect ?: return null
        if (account.expiry < today) return null
        return apiKeys.load(athlete, account.key)
    }
}
