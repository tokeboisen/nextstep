package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.time.Instant

// Bounded context Training Plan, use case "Complete workout":
// ProducktOwner/contexts/training/models/Feature-004-complete-workout.yaml
//
// CMD-05 "Complete with activity file" reads a FIT or TCX file into AGG-05 "Completed activity". The file is never kept:
// it is read into this model and the bytes are dropped. GPS positions, names, notes and the device's serial number are
// never read into the model; Device is only the product name (Feature-004, rule on AGG-05).

/** The format of an activity file (AGG-05 "File type"). */
enum class ActivityFileType { FIT, TCX }

/** A file that cannot be used. [message] is shown to the athlete in English, e.g. "Only a run can complete a workout." */
class InvalidActivityFileException(message: String) : RuntimeException(message)

/** One second (or one trackpoint) of the run. Positions are never read into this model. */
data class ActivitySample(
    val offsetSec: Int,
    val distanceM: Double?,
    val speedMps: Double?,
    val hr: Int?,
    val cadenceSpm: Int?,
    val altitudeM: Double?,
    val strideLengthM: Double?,
    val groundContactMs: Double?,
    val groundContactBalancePct: Double?,
    val verticalOscillationCm: Double?,
    val verticalRatioPct: Double?,
)

/** A lap as the watch recorded it. [workoutStepIndex] is the FIT wkt_step_index when the watch ran a structured workout. */
data class ActivityLap(
    val startOffsetSec: Int,
    val durationSec: Int,
    val distanceM: Double,
    val trigger: String?,
    val workoutStepIndex: Int?,
    val intensityActive: Boolean?,
)

/** An activity file read into the fields of AGG-05 "Completed activity" (Feature-004). */
data class ParsedActivity(
    val fileType: ActivityFileType,
    val start: Instant,
    /** Product name only (e.g. "Forerunner 965" or "Garmin product 4315"), never serial numbers. */
    val device: String?,
    /** Elapsed time. */
    val durationSec: Int,
    /** Timer time. */
    val movingTimeSec: Int?,
    val distanceM: Double,
    val avgHr: Int?,
    val maxHr: Int?,
    val cadenceSpm: Int?,
    val elevationGainM: Int?,
    val elevationLossM: Int?,
    val aerobicEffect: Double?,
    val anaerobicEffect: Double?,
    /** RPE 1–10 (FIT workout_rpe / 10). */
    val effort: Int?,
    /** 0, 25, 50, 75, 100 (FIT workout_feel). */
    val feel: Int?,
    val laps: List<ActivityLap>,
    /** Per second for FIT records, per trackpoint for TCX; offset from start. */
    val samples: List<ActivitySample>,
)

/**
 * Reads an activity file for CMD-05 "Complete with activity file" (Feature-004): a FIT file or a TCX file of at most
 * 10 MB that holds one run. A file that cannot be read, is not a run, holds more than one activity or starts in the
 * future is rejected with the reason ([InvalidActivityFileException]).
 */
object ActivityFiles {
    const val MAX_BYTES = 10 * 1024 * 1024

    internal const val UNREADABLE = "The file could not be read. Upload a FIT or TCX file from Garmin."
    internal const val NOT_A_RUN = "Only a run can complete a workout."
    internal const val NOT_ONE_RUN = "The file must hold one run."
    internal const val IN_THE_FUTURE = "The run starts in the future."
    internal const val TOO_LARGE = "The file is larger than 10 MB."

    /** A run may start this much after now (clocks on watches and servers differ a little). */
    private const val FUTURE_TOLERANCE_SEC = 5L * 60

    /** Reads [bytes]; the type is detected from the content (FIT header ".FIT", or XML TrainingCenterDatabase). */
    fun read(bytes: ByteArray): ParsedActivity = read(bytes, Instant.now())

    /** [read] with the current time given, so tests can check the rule on runs in the future. */
    internal fun read(bytes: ByteArray, now: Instant): ParsedActivity {
        if (bytes.size > MAX_BYTES) throw InvalidActivityFileException(TOO_LARGE)
        if (bytes.isEmpty()) throw InvalidActivityFileException(UNREADABLE)
        val activity = when {
            FitReader.isFit(bytes) -> FitReader.read(bytes)
            TcxReader.isTcx(bytes) -> TcxReader.read(bytes)
            else -> throw InvalidActivityFileException(UNREADABLE)
        }
        if (activity.start.isAfter(now.plusSeconds(FUTURE_TOLERANCE_SEC))) {
            throw InvalidActivityFileException(IN_THE_FUTURE)
        }
        return activity
    }
}

/** Helpers shared by the FIT and TCX readers. */
internal object ActivityMath {
    /** Altitude samples are smoothed with a centred moving average over this many samples before gain and loss are summed. */
    const val ALTITUDE_SMOOTHING_SAMPLES = 5

    /** Elevation gain and loss (whole metres) of [altitudes] in time order, after smoothing; null without altitude. */
    fun elevation(altitudes: List<Double>): Pair<Int, Int>? {
        if (altitudes.isEmpty()) return null
        val half = ALTITUDE_SMOOTHING_SAMPLES / 2
        val smoothed = altitudes.indices.map { i ->
            val from = maxOf(0, i - half)
            val to = minOf(altitudes.size - 1, i + half)
            (from..to).sumOf { altitudes[it] } / (to - from + 1)
        }
        var gain = 0.0
        var loss = 0.0
        for (i in 1 until smoothed.size) {
            val delta = smoothed[i] - smoothed[i - 1]
            if (delta > 0) gain += delta else loss -= delta
        }
        return Pair(Math.round(gain).toInt(), Math.round(loss).toInt())
    }
}
