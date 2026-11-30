package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.time.Instant

// Bounded context Training Plan, use case "Complete workout":
// ProducktOwner/contexts/training/models/Feature-004-complete-workout.yaml
//
// CMD-05 "Complete with activity file": reads a FIT file (Garmin's binary activity format) into AGG-05 "Completed
// activity". Own decoder of the FIT protocol (file header, definition and data messages, compressed-timestamp headers,
// developer fields, both byte orders). Only the fields AGG-05 needs are decoded; every other field is skipped unread, so
// GPS positions (record fields 0 and 1), names and serial numbers are never read (Feature-004, rule on AGG-05).

/** The decoded fields of one FIT data message: field number → raw value (first element), invalid values left out. */
private class FitMessage(val global: Int, val fields: Map<Int, Long>, val strings: Map<Int, String>) {
    operator fun get(field: Int): Long? = fields[field]
}

private class FitFieldDef(val number: Int, val size: Int, val baseType: Int)

private class FitDefinition(val global: Int, val bigEndian: Boolean, val fields: List<FitFieldDef>, val developerBytes: Int)

internal object FitReader {
    /** FIT timestamps are seconds since 1989-12-31T00:00:00Z. */
    private val FIT_EPOCH: Instant = Instant.parse("1989-12-31T00:00:00Z")

    private const val MESG_FILE_ID = 0
    private const val MESG_SPORT = 12
    private const val MESG_SESSION = 18
    private const val MESG_LAP = 19
    private const val MESG_RECORD = 20
    private const val MESG_ACTIVITY = 34
    private const val FIELD_TIMESTAMP = 253

    private const val FILE_TYPE_ACTIVITY = 4L
    private const val SPORT_RUNNING = 1L
    private const val MANUFACTURER_GARMIN = 1L

    /**
     * The fields read per message. Everything else is skipped unread: in particular record fields 0 and 1
     * (position_lat, position_long) and file_id field 3 (serial_number) are never decoded.
     */
    private val WANTED: Map<Int, Set<Int>> = mapOf(
        // type, manufacturer, product, product_name
        MESG_FILE_ID to setOf(0, 1, 2, 8),
        // sport
        MESG_SPORT to setOf(0),
        // start_time, sport, sub_sport, total_elapsed_time, total_timer_time, total_distance, avg/max heart rate,
        // avg_cadence, total_ascent, total_descent, total_training_effect, avg_fractional_cadence,
        // total_anaerobic_training_effect, workout_feel, workout_rpe
        MESG_SESSION to setOf(2, 5, 6, 7, 8, 9, 16, 17, 18, 22, 23, 24, 92, 137, 192, 193),
        // start_time, total_elapsed_time, total_distance, intensity, lap_trigger, wkt_step_index
        MESG_LAP to setOf(2, 7, 9, 23, 24, 71),
        // altitude, heart_rate, cadence, distance, speed, vertical_oscillation, stance_time, fractional_cadence,
        // enhanced_speed, enhanced_altitude, vertical_ratio, stance_time_balance, step_length
        MESG_RECORD to setOf(2, 3, 4, 5, 6, 39, 41, 53, 73, 78, 83, 84, 85),
        MESG_ACTIVITY to setOf(1),
    )

    /** Product names of common Garmin running watches (FIT profile, garmin_product). Others are "Garmin product <id>". */
    private val GARMIN_PRODUCTS = mapOf(
        4024L to "Forerunner 955",
        4257L to "Forerunner 265",
        4258L to "Forerunner 265S",
        4315L to "Forerunner 965",
    )

    private val LAP_TRIGGERS = listOf(
        "manual", "time", "distance", "position_start", "position_lap", "position_waypoint", "position_marked",
        "session_end", "fitness_equipment",
    )

    fun isFit(bytes: ByteArray): Boolean =
        bytes.size >= 12 && (bytes[0].toInt() == 12 || bytes[0].toInt() == 14) &&
            bytes[8] == '.'.code.toByte() && bytes[9] == 'F'.code.toByte() &&
            bytes[10] == 'I'.code.toByte() && bytes[11] == 'T'.code.toByte()

    fun read(bytes: ByteArray): ParsedActivity = toActivity(decode(bytes))

    // --- Decoding ---------------------------------------------------------------------------------------------------

    private fun decode(bytes: ByteArray): List<FitMessage> {
        val headerSize = bytes[0].toInt() and 0xFF
        if (bytes.size < headerSize) unreadable()
        val dataSize = readUnsigned(bytes, 4, 4, bigEndian = false)
        if (dataSize <= 0 || headerSize + dataSize > bytes.size) unreadable()
        val end = (headerSize + dataSize).toInt()

        val definitions = HashMap<Int, FitDefinition>()
        val messages = ArrayList<FitMessage>()
        var lastTimestamp: Long? = null
        var pos = headerSize
        try {
            while (pos < end) {
                val header = bytes[pos].toInt() and 0xFF
                pos++
                if ((header and 0x80) != 0) {
                    // Compressed-timestamp header: a data message with a 5-bit time offset.
                    val local = (header shr 5) and 0x03
                    val offset = (header and 0x1F).toLong()
                    val definition = definitions[local] ?: unreadable()
                    val last = lastTimestamp ?: unreadable()
                    var timestamp = (last and 0x1F.inv().toLong()) + offset
                    if (offset < (last and 0x1F)) timestamp += 0x20
                    lastTimestamp = timestamp
                    val message = readData(bytes, pos, end, definition, timestamp)
                    pos += message.second
                    message.first?.let { messages += it }
                } else if ((header and 0x40) != 0) {
                    val local = header and 0x0F
                    val hasDeveloperFields = (header and 0x20) != 0
                    val (definition, length) = readDefinition(bytes, pos, end, hasDeveloperFields)
                    definitions[local] = definition
                    pos += length
                } else {
                    val local = header and 0x0F
                    val definition = definitions[local] ?: unreadable()
                    val message = readData(bytes, pos, end, definition, null)
                    pos += message.second
                    message.first?.let { msg ->
                        msg[FIELD_TIMESTAMP]?.let { lastTimestamp = it }
                        messages += msg
                    }
                }
            }
        } catch (e: IndexOutOfBoundsException) {
            unreadable()
        }
        if (pos != end) unreadable()
        return messages
    }

    private fun readDefinition(bytes: ByteArray, start: Int, end: Int, hasDeveloperFields: Boolean): Pair<FitDefinition, Int> {
        var pos = start
        need(pos + 5, end)
        val bigEndian = bytes[pos + 1].toInt() == 1
        val global = readUnsigned(bytes, pos + 2, 2, bigEndian).toInt()
        val count = bytes[pos + 4].toInt() and 0xFF
        pos += 5
        need(pos + count * 3, end)
        val fields = (0 until count).map { i ->
            val at = pos + i * 3
            FitFieldDef(bytes[at].toInt() and 0xFF, bytes[at + 1].toInt() and 0xFF, bytes[at + 2].toInt() and 0xFF)
        }
        pos += count * 3
        var developerBytes = 0
        if (hasDeveloperFields) {
            need(pos + 1, end)
            val devCount = bytes[pos].toInt() and 0xFF
            pos++
            need(pos + devCount * 3, end)
            for (i in 0 until devCount) developerBytes += bytes[pos + i * 3 + 1].toInt() and 0xFF
            pos += devCount * 3
        }
        return Pair(FitDefinition(global, bigEndian, fields, developerBytes), pos - start)
    }

    /** Reads one data message; returns the message (null when it is not needed) and its length in bytes. */
    private fun readData(bytes: ByteArray, start: Int, end: Int, definition: FitDefinition, timestamp: Long?): Pair<FitMessage?, Int> {
        val length = definition.fields.sumOf { it.size } + definition.developerBytes
        need(start + length, end)
        val wanted = WANTED[definition.global] ?: return Pair(null, length)
        val values = HashMap<Int, Long>()
        val strings = HashMap<Int, String>()
        var pos = start
        for (field in definition.fields) {
            if (field.number in wanted || field.number == FIELD_TIMESTAMP) {
                if ((field.baseType and 0x1F) == 7) {
                    readString(bytes, pos, field.size)?.let { strings[field.number] = it }
                } else {
                    readValue(bytes, pos, field, definition.bigEndian)?.let { values[field.number] = it }
                }
            }
            pos += field.size
        }
        timestamp?.let { values[FIELD_TIMESTAMP] = it }
        return Pair(FitMessage(definition.global, values, strings), length)
    }

    /** The first element of an integer field, or null for an invalid value (0xFF, 0xFFFF, 0x7FFFFFFF …) or float types. */
    private fun readValue(bytes: ByteArray, pos: Int, field: FitFieldDef, bigEndian: Boolean): Long? {
        val (size, signed, zeroInvalid) = when (field.baseType and 0x1F) {
            0, 2, 13 -> Triple(1, false, false) // enum, uint8, byte
            1 -> Triple(1, true, false) // sint8
            10 -> Triple(1, false, true) // uint8z
            3 -> Triple(2, true, false) // sint16
            4 -> Triple(2, false, false) // uint16
            11 -> Triple(2, false, true) // uint16z
            5 -> Triple(4, true, false) // sint32
            6 -> Triple(4, false, false) // uint32
            12 -> Triple(4, false, true) // uint32z
            else -> return null // float32/64, 64-bit integers and strings are not needed
        }
        if (field.size < size) return null
        val raw = readUnsigned(bytes, pos, size, bigEndian)
        val bits = size * 8
        return when {
            zeroInvalid -> if (raw == 0L) null else raw
            signed -> {
                val invalid = (1L shl (bits - 1)) - 1
                if (raw == invalid) null else if (raw >= (1L shl (bits - 1))) raw - (1L shl bits) else raw
            }
            else -> if (raw == (1L shl bits) - 1) null else raw
        }
    }

    private fun readString(bytes: ByteArray, pos: Int, size: Int): String? {
        var length = 0
        while (length < size && bytes[pos + length] != 0.toByte()) length++
        return if (length == 0) null else String(bytes, pos, length, Charsets.UTF_8)
    }

    private fun readUnsigned(bytes: ByteArray, pos: Int, size: Int, bigEndian: Boolean): Long {
        var value = 0L
        for (i in 0 until size) {
            val b = (bytes[pos + i].toLong() and 0xFF)
            value = if (bigEndian) (value shl 8) or b else value or (b shl (8 * i))
        }
        return value
    }

    private fun need(position: Int, end: Int) {
        if (position > end) unreadable()
    }

    private fun unreadable(): Nothing = throw InvalidActivityFileException(ActivityFiles.UNREADABLE)

    // --- Mapping to AGG-05 ------------------------------------------------------------------------------------------

    private fun toActivity(messages: List<FitMessage>): ParsedActivity {
        val fileId = messages.firstOrNull { it.global == MESG_FILE_ID }
        if (fileId?.get(0)?.let { it != FILE_TYPE_ACTIVITY } == true) throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        val sessions = messages.filter { it.global == MESG_SESSION }
        if (sessions.size > 1) throw InvalidActivityFileException(ActivityFiles.NOT_ONE_RUN)
        val session = sessions.singleOrNull() ?: throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        val sport = session[5] ?: messages.firstOrNull { it.global == MESG_SPORT }?.get(0)
        if (sport != SPORT_RUNNING) throw InvalidActivityFileException(ActivityFiles.NOT_A_RUN)

        val records = messages.filter { it.global == MESG_RECORD && it[FIELD_TIMESTAMP] != null }
        val startTs = session[2] ?: records.firstOrNull()?.get(FIELD_TIMESTAMP) ?: throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        val start = FIT_EPOCH.plusSeconds(startTs)

        val samples = records.map { record -> sample(record, startTs) }
        val laps = messages.filter { it.global == MESG_LAP }.map { lap(it, startTs) }.sortedBy { it.startOffsetSec }

        val lastOffset = samples.lastOrNull()?.offsetSec ?: 0
        val durationSec = session[7]?.let { Math.round(it / 1000.0).toInt() } ?: lastOffset
        val distanceM = session[9]?.let { it / 100.0 }
            ?: samples.lastOrNull { it.distanceM != null }?.distanceM ?: 0.0
        val cadence = session[18]?.let { strides ->
            Math.round((strides + (session[92] ?: 0L) / 128.0) * 2).toInt()
        }
        val elevation = if (session[22] == null || session[23] == null) {
            ActivityMath.elevation(samples.mapNotNull { it.altitudeM })
        } else {
            null
        }

        return ParsedActivity(
            fileType = ActivityFileType.FIT,
            start = start,
            device = fileId?.let { device(it) },
            durationSec = durationSec,
            movingTimeSec = session[8]?.let { Math.round(it / 1000.0).toInt() },
            distanceM = distanceM,
            avgHr = session[16]?.toInt(),
            maxHr = session[17]?.toInt(),
            cadenceSpm = cadence,
            elevationGainM = session[22]?.toInt() ?: elevation?.first,
            elevationLossM = session[23]?.toInt() ?: elevation?.second,
            aerobicEffect = session[24]?.let { it / 10.0 },
            anaerobicEffect = session[137]?.let { it / 10.0 },
            effort = session[193]?.let { Math.round(it / 10.0).toInt() }?.takeIf { it in 1..10 },
            feel = session[192]?.toInt()?.takeIf { it in 0..100 },
            laps = laps,
            samples = samples,
        )
    }

    private fun device(fileId: FitMessage): String? {
        fileId.strings[8]?.let { return it }
        val product = fileId[2] ?: return null
        return if (fileId[1] == MANUFACTURER_GARMIN) GARMIN_PRODUCTS[product] ?: "Garmin product $product" else "Product $product"
    }

    private fun sample(record: FitMessage, startTs: Long): ActivitySample {
        val cadence = record[4]?.let { strides -> Math.round((strides + (record[53] ?: 0L) / 128.0) * 2).toInt() }
        val speed = (record[73] ?: record[6])?.let { it / 1000.0 }
        val altitude = (record[78] ?: record[2])?.let { it / 5.0 - 500.0 }
        return ActivitySample(
            offsetSec = maxOf(0L, record[FIELD_TIMESTAMP]!! - startTs).toInt(),
            distanceM = record[5]?.let { it / 100.0 },
            speedMps = speed,
            hr = record[3]?.toInt(),
            cadenceSpm = cadence,
            altitudeM = altitude,
            strideLengthM = record[85]?.let { it / 10.0 / 1000.0 },
            groundContactMs = record[41]?.let { it / 10.0 },
            groundContactBalancePct = record[84]?.let { it / 100.0 },
            verticalOscillationCm = record[39]?.let { it / 10.0 / 10.0 },
            verticalRatioPct = record[83]?.let { it / 100.0 },
        )
    }

    private fun lap(lap: FitMessage, startTs: Long): ActivityLap {
        val intensity = lap[23]
        return ActivityLap(
            startOffsetSec = maxOf(0L, (lap[2] ?: startTs) - startTs).toInt(),
            durationSec = lap[7]?.let { Math.round(it / 1000.0).toInt() } ?: 0,
            distanceM = lap[9]?.let { it / 100.0 } ?: 0.0,
            trigger = lap[24]?.let { LAP_TRIGGERS.getOrNull(it.toInt()) },
            workoutStepIndex = lap[71]?.toInt(),
            // intensity: 0 active, 1 rest, 2 warmup, 3 cooldown, 4 recovery, 5 interval, 6 other
            intensityActive = intensity?.let { it == 0L || it == 5L },
        )
    }
}
