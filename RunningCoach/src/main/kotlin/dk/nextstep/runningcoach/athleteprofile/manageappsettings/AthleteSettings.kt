package dk.nextstep.runningcoach.athleteprofile.manageappsettings

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context Athlete Profile, use case "Manage app settings":
// ProducktOwner/contexts/athlete-profile/features/Feature-008-manage-app-settings.md
//
// None of the events contain the key, not even encrypted: [key] is the id of the row in garmin_connect_keys
// (GarminApiKeys), which can be deleted when the key is discarded.

/**
 * EVT-02 "Garmin Connect API key updated" (AGG-02 Athlete Settings: Garmin Connect API Key). [key] refers to the
 * encrypted key; [expiry] is the expiry date the athlete entered with the key, because Garmin does not return it.
 */
data class GarminConnectApiKeyUpdated(val key: UUID, val expiry: LocalDate) {
    companion object {
        const val TYPE = "GarminConnectApiKeyUpdated"
    }
}

/** EVT-01 "Garmin Connected": Garmin Connect (EXT-01) accepted the key [key] on CMD-01 "Get userprofile/settings". */
data class GarminConnected(val key: UUID) {
    companion object {
        const val TYPE = "GarminConnected"
    }
}

/**
 * EVT-03 "Garmin connection failed": Garmin Connect rejected the key [key], or Garmin could not be reached. The key has
 * been discarded. [reason] is the reason VIEW-01 "Athlete Settings" shows, and is therefore in English.
 */
data class GarminConnectionFailed(val key: UUID, val reason: String) {
    companion object {
        const val TYPE = "GarminConnectionFailed"
    }
}

/**
 * EVT-04 "Garmin Connect account connected" (AGG-03 Athlete Settings: Garmin Connect › Key, Expiry and Connected). [key]
 * is the key Feature-004 uses for Garmin Connect from now on; [connected] is the time it was connected.
 */
data class GarminConnectAccountConnected(val key: UUID, val expiry: LocalDate, val connected: Instant) {
    companion object {
        const val TYPE = "GarminConnectAccountConnected"
    }
}

/**
 * A key the athlete has set with CMD-02 (EVT-02), and what Garmin said about it: [accepted] after EVT-01, [failure] with
 * the reason after EVT-03. If neither is set, the key has not been checked yet.
 */
data class GarminConnectApiKey(
    val key: UUID,
    val expiry: LocalDate,
    val updated: Instant,
    val accepted: Boolean,
    val failure: String?,
    val failed: Instant?,
)

/** AGG-03's field Garmin Connect: the key, its expiry date and the time it was connected (EVT-04). */
data class GarminConnectAccount(val key: UUID, val expiry: LocalDate, val connected: Instant)

/**
 * The athlete's Athlete Settings rebuilt from the stream `athlete-settings:<username>`. AGG-02 to AGG-04 are the same
 * concept, Athlete Settings in Athlete Profile, and therefore share a stream. Athlete Settings is a different concept from
 * Athlete (Feature-002), so it has its own stream.
 */
data class AthleteSettings(
    val version: Long,
    /** AGG-02: the keys the athlete has set, in the order they were set. */
    val apiKeys: List<GarminConnectApiKey>,
    /** AGG-03: the connected Garmin Connect account; null until a key is connected. */
    val garminConnect: GarminConnectAccount?,
    /** AGG-04: coach feedback with or without AI (EVT-05). */
    val coachFeedback: CoachFeedbackSettings = CoachFeedbackSettings.DEFAULT,
) {
    fun apiKey(key: UUID): GarminConnectApiKey? = apiKeys.lastOrNull { it.key == key }
}

/** Athlete Settings in the event store, one stream per athlete. */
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
                CoachFeedbackSet.TYPE -> jsonMapper.readValue(event.data, CoachFeedbackSet::class.java).let {
                    settings.copy(coachFeedback = CoachFeedbackSettings(it.aiFeedback, it.aiKey))
                }
                else -> settings
            }.copy(version = event.version)
        }

    /** Stores [event] with the type [type] on top of [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    companion object {
        fun streamId(athlete: Athlete) = "athlete-settings:${athlete.username}"
    }
}
