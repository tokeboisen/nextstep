package dk.nextstep.runningcoach.garminconnect

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

// EXT-01 "Garmin Connect" in Feature-004 "Complete workout" and Feature-008 "Manage app settings": the Garmin
// Connect Personal API, which can only read (the athlete's activities, the workouts performed in them, and the heart
// rate zones).
//
// The package is the anti-corruption layer that Feature-008 SVC-02/SVC-03 "Garmin Connect Service" describes: the
// interface GarminConnect and the types here are what the rest of the app sees. Garmin's JSON, paths and error codes
// stay in HttpGarminConnect.

/**
 * A Garmin Connect Personal API key in plain text. It must never be logged or shown, so [toString] hides it, and
 * the class is not a data class.
 */
class GarminApiKey(val value: String) {
    override fun toString(): String = "GarminApiKey(***)"
}

/** Garmin rejected the key, e.g. because it is wrong, expired or deleted on Garmin Connect Web. */
class GarminKeyRejectedException : RuntimeException("Garmin Connect rejected the key")

/**
 * Garmin Connect could not be reached or answered with an error that is not about the key. The message never contains
 * the key.
 */
class GarminUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** An interval in an activity as Garmin summarises it (e.g. all "Run" intervals in an interval workout together). */
enum class IntervalKind { WARM_UP, RUN, RECOVERY, REST, COOL_DOWN }

/**
 * An activity from Garmin Connect with the data the app uses. All fields except [id] and [running] are null when Garmin
 * does not have them. [distance] is km, [duration] and [movingTime] seconds, [averagePace] and [ltPace] seconds per km,
 * [cadence] steps per minute. [running] is true for runs and Garmin's subtypes of running (e.g. treadmill, track and
 * trail).
 *
 * [effort] is the athlete's own rating of the effort from 1 to 10, [feel] the athlete's rating of how it went, from
 * 0 (very weak) to 100 (very strong), and [compliance] Garmin's rating in percent of how well the workout was followed.
 * [workoutName] is the name of the workout performed in the activity. The list of activities does not have
 * [workoutName], [intervals] and the ratings Garmin only gives for a single activity.
 */
data class GarminActivity(
    val id: Long,
    val running: Boolean,
    val name: String? = null,
    val activityType: String? = null,
    val start: LocalDateTime? = null,
    val workoutName: String? = null,
    val distance: BigDecimal? = null,
    val duration: Long? = null,
    val movingTime: Long? = null,
    val averagePace: Int? = null,
    val averageHr: Int? = null,
    val maxHr: Int? = null,
    val cadence: Int? = null,
    val trainingLoad: BigDecimal? = null,
    val aerobicEffect: BigDecimal? = null,
    val anaerobicEffect: BigDecimal? = null,
    val effort: Int? = null,
    val feel: Int? = null,
    val compliance: Int? = null,
    val ltHr: Int? = null,
    val ltPace: Int? = null,
    val intervals: List<GarminInterval> = emptyList(),
)

/** An interval: [count] repetitions of [kind] with total [distance] (km) and [duration] (seconds). */
data class GarminInterval(
    val kind: IntervalKind,
    val count: Int?,
    val distance: BigDecimal?,
    val duration: Long?,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
)

/**
 * The port to the Garmin Connect Personal API. Each method takes the athlete's key; the access token the key is exchanged
 * for is the implementation's business. All methods throw [GarminKeyRejectedException] when Garmin rejects the key, and
 * [GarminUnavailableException] when Garmin cannot be reached.
 */
interface GarminConnect {

    /** Feature-008 CMD-01 "Get userprofile/settings": fetches the athlete's profile settings to check the connection. */
    fun getUserProfileSettings(key: GarminApiKey)

    /** The athlete's activities starting from [from] up to and including [to] (local date), newest first. */
    fun activities(key: GarminApiKey, from: LocalDate, to: LocalDate): List<GarminActivity>

    /** One activity with intervals and the workout performed in it, or null if Garmin does not know it. */
    fun activity(key: GarminApiKey, id: Long): GarminActivity?

    /**
     * Feature-004 version 29: the activity's original FIT file, so a run from the Garmin list gets periods and running
     * dynamics like an uploaded file; null when the API does not give it. It never throws.
     */
    fun activityFile(key: GarminApiKey, id: Long): ByteArray? = null
}
