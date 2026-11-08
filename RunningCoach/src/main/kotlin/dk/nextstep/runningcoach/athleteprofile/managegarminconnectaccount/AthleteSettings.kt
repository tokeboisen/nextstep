package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context Athlete Profile, use case "Manage Garmin Connect Account":
// ProducktOwner/features/Feature-008-manage-garmin-connect-account.md
//
// Ingen af eventsene indeholder nøglen, heller ikke krypteret: [key] er id'et på rækken i garmin_connect_keys
// (GarminApiKeys), som kan slettes, når nøglen kasseres.

/**
 * EVT-02 "Garmin Connect API key updated" (AGG-02 Athlete Settings: Garmin Connect API Key). [key] henviser til den
 * krypterede nøgle; [expiry] er den udløbsdato, atleten har tastet med nøglen, fordi Garmin ikke returnerer den.
 */
data class GarminConnectApiKeyUpdated(val key: UUID, val expiry: LocalDate) {
    companion object {
        const val TYPE = "GarminConnectApiKeyUpdated"
    }
}

/** EVT-01 "Garmin Connected": Garmin Connect (EXT-01) accepterede nøglen [key] ved CMD-01 "Get userprofile/settings". */
data class GarminConnected(val key: UUID) {
    companion object {
        const val TYPE = "GarminConnected"
    }
}

/**
 * EVT-03 "Garmin connection failed": Garmin Connect afviste nøglen [key], eller Garmin kunne ikke nås. Nøglen er kasseret.
 * [reason] er begrundelsen, VIEW-01 "Athlete Settings" viser, og er derfor på engelsk.
 */
data class GarminConnectionFailed(val key: UUID, val reason: String) {
    companion object {
        const val TYPE = "GarminConnectionFailed"
    }
}

/**
 * EVT-04 "Garmin Connect account connected" (AGG-03 Athlete Settings: Garmin Connect › Key, Expiry og Connected). [key]
 * er den nøgle, Feature-004 bruger til Garmin Connect fra nu af; [connected] er tidspunktet, den blev forbundet.
 */
data class GarminConnectAccountConnected(val key: UUID, val expiry: LocalDate, val connected: Instant) {
    companion object {
        const val TYPE = "GarminConnectAccountConnected"
    }
}

/**
 * En nøgle, atleten har sat med CMD-02 (EVT-02), og hvad Garmin sagde til den: [accepted] efter EVT-01, [failure] med
 * begrundelsen efter EVT-03. Er ingen af dem sat, er nøglen ikke tjekket endnu.
 */
data class GarminConnectApiKey(
    val key: UUID,
    val expiry: LocalDate,
    val updated: Instant,
    val accepted: Boolean,
    val failure: String?,
    val failed: Instant?,
)

/** AGG-03's felt Garmin Connect: nøglen, dens udløbsdato og tidspunktet, den blev forbundet (EVT-04). */
data class GarminConnectAccount(val key: UUID, val expiry: LocalDate, val connected: Instant)

/**
 * Atletens Athlete Settings genopbygget fra streamen `athlete-settings:<username>`. AGG-02 og AGG-03 er samme concept,
 * Athlete Settings i Athlete Profile, og deler derfor stream. Athlete Settings er et andet concept end Athlete
 * (Feature-002), så det har sin egen stream.
 */
data class AthleteSettings(
    val version: Long,
    /** AGG-02: nøglerne, atleten har sat, i den rækkefølge, de blev sat. */
    val apiKeys: List<GarminConnectApiKey>,
    /** AGG-03: den forbundne Garmin Connect-konto; null, før en nøgle er forbundet. */
    val garminConnect: GarminConnectAccount?,
) {
    fun apiKey(key: UUID): GarminConnectApiKey? = apiKeys.lastOrNull { it.key == key }
}

/** Athlete Settings i event store, én stream pr. atlet. */
@Component
class AthleteSettingsStore(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(athlete: Athlete): AthleteSettings =
        eventStore.readStream(streamId(athlete)).fold(AthleteSettings(0L, emptyList(), null)) { settings, event ->
            when (event.type) {
                GarminConnectApiKeyUpdated.TYPE -> jsonMapper.readValue(event.data, GarminConnectApiKeyUpdated::class.java).let {
                    settings.copy(apiKeys = settings.apiKeys + GarminConnectApiKey(it.key, it.expiry, event.recordedAt, false, null, null))
                }
                GarminConnected.TYPE -> jsonMapper.readValue(event.data, GarminConnected::class.java).let { connected ->
                    settings.copy(apiKeys = settings.apiKeys.map { if (it.key == connected.key) it.copy(accepted = true) else it })
                }
                GarminConnectionFailed.TYPE -> jsonMapper.readValue(event.data, GarminConnectionFailed::class.java).let { failed ->
                    settings.copy(
                        apiKeys = settings.apiKeys.map {
                            if (it.key == failed.key) it.copy(failure = failed.reason, failed = event.recordedAt) else it
                        },
                    )
                }
                GarminConnectAccountConnected.TYPE -> jsonMapper.readValue(event.data, GarminConnectAccountConnected::class.java).let {
                    settings.copy(garminConnect = GarminConnectAccount(it.key, it.expiry, it.connected))
                }
                else -> settings
            }.copy(version = event.version)
        }

    /** Gemmer [event] med typen [type] oven på [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "athlete-settings:${athlete.username}"
    }
}
