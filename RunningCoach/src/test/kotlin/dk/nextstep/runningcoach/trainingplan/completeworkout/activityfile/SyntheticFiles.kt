package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.io.ByteArrayOutputStream
import java.time.Instant

// Test helpers for Feature-004 CMD-05 "Complete with activity file": synthetic FIT and TCX files, so no real activity file
// with GPS positions is ever committed.

/** FIT base types used by the encoder. */
enum class FitType(val code: Int, val size: Int) {
    ENUM(0x00, 1), SINT8(0x01, 1), UINT8(0x02, 1), SINT16(0x83, 2), UINT16(0x84, 2), SINT32(0x85, 4), UINT32(0x86, 4),
    STRING(0x07, 0), UINT8Z(0x0A, 1), UINT16Z(0x8B, 2), UINT32Z(0x8C, 4), BYTE(0x0D, 1);

    /** The invalid value of the type, written for a null value. */
    val invalid: Long
        get() = when (this) {
            SINT8 -> 0x7F
            SINT16 -> 0x7FFF
            SINT32 -> 0x7FFFFFFF
            UINT8Z, UINT16Z, UINT32Z -> 0
            else -> (1L shl (size * 8)) - 1
        }
}

class FitField(val number: Int, val type: FitType, val size: Int = type.size)

/** A minimal FIT encoder: file header, definition and data messages (normal or compressed timestamp) and CRC. */
class FitEncoder {
    private val body = ByteArrayOutputStream()
    private val definitions = HashMap<Int, Pair<List<FitField>, Boolean>>()
    private val developerSizes = HashMap<Int, Int>()

    /** A definition message for local type [local]. [developerFieldSizes] adds developer fields of those sizes. */
    fun define(local: Int, global: Int, fields: List<FitField>, bigEndian: Boolean = false, developerFieldSizes: List<Int> = emptyList()) {
        val header = 0x40 or local or (if (developerFieldSizes.isNotEmpty()) 0x20 else 0)
        body.write(header)
        body.write(0)
        body.write(if (bigEndian) 1 else 0)
        writeInt(global.toLong(), 2, bigEndian)
        body.write(fields.size)
        for (field in fields) {
            body.write(field.number)
            body.write(field.size)
            body.write(field.type.code)
        }
        if (developerFieldSizes.isNotEmpty()) {
            body.write(developerFieldSizes.size)
            developerFieldSizes.forEachIndexed { i, size ->
                body.write(i)
                body.write(size)
                body.write(0)
            }
        }
        definitions[local] = Pair(fields, bigEndian)
        developerSizes[local] = developerFieldSizes.sum()
    }

    /** A data message; [values] in the order of the definition's fields (Long, String or null for invalid). */
    fun data(local: Int, vararg values: Any?) {
        body.write(local)
        writeValues(local, values)
    }

    /** A data message with a compressed-timestamp header ([timeOffset] is the timestamp's 5 lowest bits). */
    fun compressed(local: Int, timeOffset: Int, vararg values: Any?) {
        require(local in 0..3)
        body.write(0x80 or (local shl 5) or (timeOffset and 0x1F))
        writeValues(local, values)
    }

    private fun writeValues(local: Int, values: Array<out Any?>) {
        val (fields, bigEndian) = definitions.getValue(local)
        require(values.size == fields.size) { "expected ${fields.size} values" }
        fields.zip(values).forEach { (field, value) ->
            if (field.type == FitType.STRING) {
                val bytes = ((value as String?) ?: "").toByteArray().copyOf(field.size)
                body.write(bytes)
            } else {
                writeInt((value as Number?)?.toLong() ?: field.type.invalid, field.type.size, bigEndian)
                repeat(field.size - field.type.size) { body.write(0xFF) }
            }
        }
        repeat(developerSizes.getValue(local)) { body.write(0x42) }
    }

    private fun writeInt(value: Long, size: Int, bigEndian: Boolean) {
        val bytes = (0 until size).map { ((value shr (8 * it)) and 0xFF).toInt() }
        (if (bigEndian) bytes.reversed() else bytes).forEach { body.write(it) }
    }

    fun build(): ByteArray {
        val data = body.toByteArray()
        val header = ByteArray(14)
        header[0] = 14
        header[1] = 0x20
        header[2] = 0x08
        header[3] = 0x08
        for (i in 0 until 4) header[4 + i] = ((data.size shr (8 * i)) and 0xFF).toByte()
        ".FIT".toByteArray().copyInto(header, 8)
        val headerCrc = crc(header, 12)
        header[12] = (headerCrc and 0xFF).toByte()
        header[13] = (headerCrc shr 8).toByte()
        val file = header + data
        val fileCrc = crc(file, file.size)
        return file + byteArrayOf((fileCrc and 0xFF).toByte(), (fileCrc shr 8).toByte())
    }

    companion object {
        private val CRC_TABLE = intArrayOf(
            0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
            0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400,
        )

        fun crc(bytes: ByteArray, length: Int): Int {
            var crc = 0
            for (i in 0 until length) {
                val b = bytes[i].toInt() and 0xFF
                var tmp = CRC_TABLE[crc and 0xF]
                crc = (crc shr 4) and 0x0FFF
                crc = crc xor tmp xor CRC_TABLE[b and 0xF]
                tmp = CRC_TABLE[crc and 0xF]
                crc = (crc shr 4) and 0x0FFF
                crc = crc xor tmp xor CRC_TABLE[(b shr 4) and 0xF]
            }
            return crc
        }

        /** Seconds since the FIT epoch 1989-12-31T00:00:00Z. */
        fun timestamp(instant: Instant): Long = instant.epochSecond - Instant.parse("1989-12-31T00:00:00Z").epochSecond
    }
}

/** One second of a synthetic run. */
data class Second(val speedMps: Double, val hr: Int, val altitudeM: Double = 10.0)

/** A lap of a synthetic run: from second [start] for [duration] seconds. */
data class SyntheticLap(val start: Int, val duration: Int, val trigger: Int, val workoutStepIndex: Int? = null, val intensity: Int? = null)

/** Builds synthetic runs as FIT and TCX files. */
object SyntheticRuns {
    val START: Instant = Instant.parse("2026-11-10T16:30:00Z")

    const val GARMIN = 1
    const val FR965 = 4315
    const val SPORT_RUNNING = 1
    const val SPORT_CYCLING = 2
    const val TRIGGER_MANUAL = 0
    const val TRIGGER_DISTANCE = 2

    fun constant(seconds: Int, speedMps: Double, hr: Int): List<Second> = List(seconds) { Second(speedMps, hr) }

    /** Cumulative distance at the start of every second; the last element is the distance at the end of the run. */
    fun distances(run: List<Second>): DoubleArray {
        val d = DoubleArray(run.size + 1)
        run.forEachIndexed { i, s -> d[i + 1] = d[i] + s.speedMps }
        return d
    }

    /** Auto laps every [every] metres (lap_trigger distance), and a last lap for the rest. */
    fun autoLaps(run: List<Second>, every: Double = 1000.0): List<SyntheticLap> {
        val d = distances(run)
        val laps = ArrayList<SyntheticLap>()
        var lapStart = 0
        var next = every
        for (t in 1..run.size) {
            if (d[t] >= next) {
                laps += SyntheticLap(lapStart, t - lapStart, TRIGGER_DISTANCE)
                lapStart = t
                next += every
            }
        }
        if (lapStart < run.size) laps += SyntheticLap(lapStart, run.size - lapStart, 7)
        return laps
    }

    /**
     * A FIT activity file of [run] (one record per second with HR, speed, distance, altitude, cadence 87 strides/min
     * plus 0.5, and running dynamics), [laps], one session and one activity message. Positions are written to the records
     * (fields 0 and 1) so the tests can check they are never read. [compressedTimestamps] writes the records after the
     * first with compressed-timestamp headers. A developer data field is added to every record.
     */
    fun fit(
        run: List<Second>,
        laps: List<SyntheticLap> = autoLaps(run),
        sport: Int = SPORT_RUNNING,
        sessions: Int = 1,
        start: Instant = START,
        feel: Int? = 50,
        rpe: Int? = 70,
        compressedTimestamps: Boolean = false,
        bigEndianRecords: Boolean = false,
        productName: String? = null,
    ): ByteArray {
        val fit = FitEncoder()
        val t0 = FitEncoder.timestamp(start)
        val distances = distances(run)

        // file_id: type, manufacturer, product, serial_number, time_created, product_name
        fit.define(0, 0, listOf(
            FitField(0, FitType.ENUM), FitField(1, FitType.UINT16), FitField(2, FitType.UINT16), FitField(3, FitType.UINT32Z),
            FitField(4, FitType.UINT32), FitField(8, FitType.STRING, 20),
        ))
        fit.data(0, 4, GARMIN, FR965, 3_456_789_012L, t0, productName)

        // record: timestamp, position_lat, position_long, altitude, heart_rate, cadence, distance, speed, vertical_oscillation,
        // stance_time, fractional_cadence, enhanced_speed, enhanced_altitude, vertical_ratio, stance_time_balance, step_length
        val recordFields = listOf(
            FitField(253, FitType.UINT32), FitField(0, FitType.SINT32), FitField(1, FitType.SINT32), FitField(2, FitType.UINT16),
            FitField(3, FitType.UINT8), FitField(4, FitType.UINT8), FitField(5, FitType.UINT32), FitField(6, FitType.UINT16),
            FitField(39, FitType.UINT16), FitField(41, FitType.UINT16), FitField(53, FitType.UINT8), FitField(73, FitType.UINT32),
            FitField(78, FitType.UINT32), FitField(83, FitType.UINT16), FitField(84, FitType.UINT16), FitField(85, FitType.UINT16),
        )
        fit.define(1, 20, recordFields, bigEndian = bigEndianRecords, developerFieldSizes = listOf(2))
        // The same record without timestamp, for compressed-timestamp headers.
        fit.define(2, 20, recordFields.drop(1), bigEndian = bigEndianRecords, developerFieldSizes = listOf(2))

        run.forEachIndexed { i, s ->
            val ts = t0 + i
            val values = arrayOf<Any?>(
                ts, 591_827_364L, 129_384_756L, null, s.hr, 87, Math.round(distances[i] * 100), null, 950, 2450, 64,
                Math.round(s.speedMps * 1000), Math.round((s.altitudeM + 500) * 5), 812, 4980, 11800,
            )
            if (compressedTimestamps && i > 0) fit.compressed(2, (ts and 0x1F).toInt(), *values.drop(1).toTypedArray())
            else fit.data(1, *values)
        }

        // lap: timestamp, start_time, total_elapsed_time, total_timer_time, total_distance, intensity, lap_trigger, wkt_step_index
        fit.define(3, 19, listOf(
            FitField(253, FitType.UINT32), FitField(2, FitType.UINT32), FitField(7, FitType.UINT32), FitField(8, FitType.UINT32),
            FitField(9, FitType.UINT32), FitField(23, FitType.ENUM), FitField(24, FitType.ENUM), FitField(71, FitType.UINT16),
        ))
        for (lap in laps) {
            val from = distances[lap.start]
            val to = distances[lap.start + lap.duration]
            fit.data(
                3, t0 + lap.start + lap.duration, t0 + lap.start, lap.duration * 1000L, lap.duration * 1000L,
                Math.round((to - from) * 100), lap.intensity, lap.trigger, lap.workoutStepIndex,
            )
        }

        // session: timestamp, start_time, sport, sub_sport, total_elapsed_time, total_timer_time, total_distance, avg_heart_rate,
        // max_heart_rate, avg_cadence, total_ascent, total_descent, total_training_effect, avg_fractional_cadence,
        // total_anaerobic_training_effect, workout_feel, workout_rpe
        fit.define(4, 18, listOf(
            FitField(253, FitType.UINT32), FitField(2, FitType.UINT32), FitField(5, FitType.ENUM), FitField(6, FitType.ENUM),
            FitField(7, FitType.UINT32), FitField(8, FitType.UINT32), FitField(9, FitType.UINT32), FitField(16, FitType.UINT8),
            FitField(17, FitType.UINT8), FitField(18, FitType.UINT8), FitField(22, FitType.UINT16), FitField(23, FitType.UINT16),
            FitField(24, FitType.UINT8), FitField(92, FitType.UINT8), FitField(137, FitType.UINT8), FitField(192, FitType.UINT8),
            FitField(193, FitType.UINT8),
        ))
        val avgHr = Math.round(run.map { it.hr }.average()).toInt()
        repeat(sessions) {
            fit.data(
                4, t0 + run.size, t0, sport, 0, run.size * 1000L + 400, (run.size - 5) * 1000L, Math.round(distances.last() * 100),
                avgHr, run.maxOf { it.hr }, 87, 12, 11, 31, 64, 8, feel, rpe,
            )
        }

        // activity: timestamp, num_sessions
        fit.define(5, 34, listOf(FitField(253, FitType.UINT32), FitField(1, FitType.UINT16)))
        fit.data(5, t0 + run.size, sessions)
        return fit.build()
    }

    /**
     * A TCX file of [run] with one lap per [laps]. [extensions] writes speed and run cadence in Garmin's ActivityExtension
     * namespace (TPX/Speed, TPX/RunCadence, LX/AvgSpeed, LX/AvgRunCadence); without, cadence is the plain Cadence element.
     */
    fun tcx(
        run: List<Second>,
        laps: List<SyntheticLap> = autoLaps(run),
        sport: String = "Running",
        extensions: Boolean = true,
        activities: Int = 1,
        start: Instant = START,
    ): String {
        val distances = distances(run)
        val activity = buildString {
            append("""<Activity Sport="$sport"><Id>$start</Id>""")
            for (lap in laps) {
                val from = distances[lap.start]
                val to = distances[lap.start + lap.duration]
                val seconds = run.subList(lap.start, lap.start + lap.duration)
                append("""<Lap StartTime="${start.plusSeconds(lap.start.toLong())}">""")
                append("<TotalTimeSeconds>${lap.duration}.0</TotalTimeSeconds><DistanceMeters>${to - from}</DistanceMeters>")
                append("<Calories>50</Calories>")
                append("<AverageHeartRateBpm><Value>${Math.round(seconds.map { it.hr }.average())}</Value></AverageHeartRateBpm>")
                append("<MaximumHeartRateBpm><Value>${seconds.maxOf { it.hr }}</Value></MaximumHeartRateBpm>")
                append("<Intensity>Active</Intensity>")
                if (!extensions) append("<Cadence>86</Cadence>")
                append("<TriggerMethod>${if (lap.trigger == SyntheticRuns.TRIGGER_MANUAL) "Manual" else "Distance"}</TriggerMethod>")
                append("<Track>")
                for (t in lap.start until lap.start + lap.duration) {
                    append("<Trackpoint><Time>${start.plusSeconds(t + 1L)}</Time>")
                    append("<Position><LatitudeDegrees>55.6718273</LatitudeDegrees><LongitudeDegrees>12.5691827</LongitudeDegrees></Position>")
                    append("<AltitudeMeters>${run[t].altitudeM}</AltitudeMeters><DistanceMeters>${distances[t + 1]}</DistanceMeters>")
                    append("<HeartRateBpm><Value>${run[t].hr}</Value></HeartRateBpm>")
                    if (extensions) {
                        append("""<Extensions><ns3:TPX><ns3:Speed>${run[t].speedMps}</ns3:Speed><ns3:RunCadence>86</ns3:RunCadence></ns3:TPX></Extensions>""")
                    } else {
                        append("<Cadence>86</Cadence>")
                    }
                    append("</Trackpoint>")
                }
                append("</Track>")
                if (extensions) {
                    append("""<Extensions><ns3:LX><ns3:AvgSpeed>${(to - from) / lap.duration}</ns3:AvgSpeed><ns3:AvgRunCadence>86</ns3:AvgRunCadence></ns3:LX></Extensions>""")
                }
                append("<Notes>A private note</Notes></Lap>")
            }
            append("""<Creator xsi:type="Device_t"><Name>Forerunner 965</Name><UnitId>3456789012</UnitId><ProductID>4315</ProductID></Creator>""")
            append("</Activity>")
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
  xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
<Activities>${activity.repeat(activities)}</Activities>
<Author xsi:type="Application_t"><Name>Connect Api</Name></Author>
</TrainingCenterDatabase>
"""
    }
}
