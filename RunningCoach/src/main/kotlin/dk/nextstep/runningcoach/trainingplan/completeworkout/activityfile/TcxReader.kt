package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.XMLConstants
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

// Bounded context Training Plan, use case "Complete workout":
// ProducktOwner/contexts/training/models/Feature-004-complete-workout.yaml
//
// CMD-05 "Complete with activity file": reads a TCX file (Garmin's Training Center format,
// TrainingParadigme/TrainingCenterDatabasev2.xsd) into AGG-05 "Completed activity". Speed and run cadence are also read
// from Garmin's extension namespace http://www.garmin.com/xmlschemas/ActivityExtension/v2 (TPX/Speed, TPX/RunCadence,
// LX/AvgSpeed, LX/AvgRunCadence). Position, Notes and the device's UnitId are never read (Feature-004, rule on AGG-05).
// A TCX file has no running dynamics; cadence at most.

internal object TcxReader {
    /**
     * Cadence in a TCX file is in strides per minute (one foot) in Garmin's exports; a run has a median of at least this
     * many steps per minute, so cadence values whose median is below it are doubled to steps per minute.
     */
    private const val MIN_STEPS_PER_MINUTE = 120

    /** Only the start of the file is searched for the root element when the type is detected. */
    private const val DETECTION_BYTES = 4096

    fun isTcx(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, DETECTION_BYTES), Charsets.UTF_8)
        return head.trimStart('﻿', ' ', '\t', '\r', '\n').startsWith("<") && head.contains("TrainingCenterDatabase")
    }

    fun read(bytes: ByteArray): ParsedActivity {
        val parsed = try {
            parse(bytes)
        } catch (e: XMLStreamException) {
            throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        } catch (e: RuntimeException) {
            if (e is InvalidActivityFileException) throw e
            throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        }
        return toActivity(parsed)
    }

    // --- Parsing ----------------------------------------------------------------------------------------------------

    private class Trackpoint {
        var time: Instant? = null
        var distanceM: Double? = null
        var altitudeM: Double? = null
        var hr: Int? = null
        var cadence: Int? = null
        var runCadence: Int? = null
        var speedMps: Double? = null
    }

    private class Lap(val start: Instant?) {
        var totalTimeSec: Double? = null
        var distanceM: Double? = null
        var avgHr: Int? = null
        var maxHr: Int? = null
        var intensity: String? = null
        var trigger: String? = null
        var avgCadence: Int? = null
        var avgSpeedMps: Double? = null
        val trackpoints = ArrayList<Trackpoint>()
    }

    private class Activity(val sport: String?) {
        var id: Instant? = null
        var device: String? = null
        val laps = ArrayList<Lap>()
    }

    /** A StAX reader that never resolves a DTD or an external entity (XXE safe). */
    private fun reader(bytes: ByteArray): XMLStreamReader {
        val factory = XMLInputFactory.newFactory()
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false)
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false)
        runCatching { factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
        runCatching { factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
        return factory.createXMLStreamReader(ByteArrayInputStream(bytes))
    }

    private fun parse(bytes: ByteArray): List<Activity> {
        val xml = reader(bytes)
        val path = ArrayList<String>()
        val activities = ArrayList<Activity>()
        var activity: Activity? = null
        var lap: Lap? = null
        var point: Trackpoint? = null
        val text = StringBuilder()
        try {
            while (xml.hasNext()) {
                when (xml.next()) {
                    XMLStreamConstants.START_ELEMENT -> {
                        val name = xml.localName
                        if (path.isEmpty() && name != "TrainingCenterDatabase") {
                            throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
                        }
                        path += name
                        text.setLength(0)
                        when {
                            name == "Activity" && parent(path) == "Activities" ->
                                activity = Activity(xml.getAttributeValue(null, "Sport")).also { activities += it }
                            name == "Lap" && activity != null ->
                                lap = Lap(xml.getAttributeValue(null, "StartTime")?.let(::instant)).also { activity.laps += it }
                            name == "Trackpoint" && lap != null -> point = Trackpoint().also { lap.trackpoints += it }
                        }
                    }
                    XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> text.append(xml.text)
                    XMLStreamConstants.END_ELEMENT -> {
                        val value = text.toString().trim()
                        element(path, value, activity, lap, point)
                        when (path.last()) {
                            "Trackpoint" -> point = null
                            "Lap" -> lap = null
                            "Activity" -> activity = null
                        }
                        path.removeAt(path.size - 1)
                        text.setLength(0)
                    }
                }
            }
        } finally {
            xml.close()
        }
        return activities
    }

    private fun parent(path: List<String>): String? = path.getOrNull(path.size - 2)

    /** Stores the value of the element that has just ended. Position, Notes and UnitId are never read. */
    private fun element(path: List<String>, value: String, activity: Activity?, lap: Lap?, point: Trackpoint?) {
        if (value.isEmpty()) return
        val name = path.last()
        val parent = parent(path)
        when {
            point != null -> when {
                name == "Time" && parent == "Trackpoint" -> point.time = instant(value)
                name == "DistanceMeters" && parent == "Trackpoint" -> point.distanceM = value.toDoubleOrNull()
                name == "AltitudeMeters" && parent == "Trackpoint" -> point.altitudeM = value.toDoubleOrNull()
                name == "Value" && parent == "HeartRateBpm" -> point.hr = value.toIntOrNull()
                name == "Cadence" && parent == "Trackpoint" -> point.cadence = value.toIntOrNull()
                name == "RunCadence" -> point.runCadence = value.toIntOrNull()
                name == "Speed" -> point.speedMps = value.toDoubleOrNull()
            }
            lap != null -> when {
                name == "TotalTimeSeconds" && parent == "Lap" -> lap.totalTimeSec = value.toDoubleOrNull()
                name == "DistanceMeters" && parent == "Lap" -> lap.distanceM = value.toDoubleOrNull()
                name == "Value" && parent == "AverageHeartRateBpm" -> lap.avgHr = value.toIntOrNull()
                name == "Value" && parent == "MaximumHeartRateBpm" -> lap.maxHr = value.toIntOrNull()
                name == "Intensity" && parent == "Lap" -> lap.intensity = value
                name == "TriggerMethod" && parent == "Lap" -> lap.trigger = value
                name == "Cadence" && parent == "Lap" -> lap.avgCadence = lap.avgCadence ?: value.toIntOrNull()
                name == "AvgRunCadence" -> lap.avgCadence = value.toIntOrNull()
                name == "AvgSpeed" -> lap.avgSpeedMps = value.toDoubleOrNull()
            }
            activity != null -> when {
                name == "Id" && parent == "Activity" -> activity.id = instant(value)
                name == "Name" && parent == "Creator" -> activity.device = value
            }
        }
    }

    private fun instant(value: String): Instant? =
        runCatching { Instant.parse(value) }.getOrNull() ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()

    // --- Mapping to AGG-05 ------------------------------------------------------------------------------------------

    private fun toActivity(activities: List<Activity>): ParsedActivity {
        if (activities.size > 1) throw InvalidActivityFileException(ActivityFiles.NOT_ONE_RUN)
        val activity = activities.singleOrNull() ?: throw InvalidActivityFileException(ActivityFiles.UNREADABLE)
        if (activity.sport != "Running") throw InvalidActivityFileException(ActivityFiles.NOT_A_RUN)

        val points = activity.laps.flatMap { it.trackpoints }.filter { it.time != null }.sortedBy { it.time }
        val start = activity.id ?: activity.laps.firstNotNullOfOrNull { it.start } ?: points.firstOrNull()?.time
            ?: throw InvalidActivityFileException(ActivityFiles.UNREADABLE)

        val rawCadences = points.mapNotNull { it.runCadence ?: it.cadence }
            .ifEmpty { activity.laps.mapNotNull { it.avgCadence } }
        val cadenceFactor = if (rawCadences.isNotEmpty() && rawCadences.sorted()[rawCadences.size / 2] < MIN_STEPS_PER_MINUTE) 2 else 1

        val samples = points.mapIndexed { i, p ->
            val offset = maxOf(0L, p.time!!.epochSecond - start.epochSecond).toInt()
            ActivitySample(
                offsetSec = offset,
                distanceM = p.distanceM,
                speedMps = p.speedMps ?: derivedSpeed(points, i),
                hr = p.hr,
                cadenceSpm = (p.runCadence ?: p.cadence)?.let { it * cadenceFactor },
                altitudeM = p.altitudeM,
                strideLengthM = null,
                groundContactMs = null,
                groundContactBalancePct = null,
                verticalOscillationCm = null,
                verticalRatioPct = null,
            )
        }

        val laps = activity.laps.map { lap ->
            ActivityLap(
                startOffsetSec = lap.start?.let { maxOf(0L, it.epochSecond - start.epochSecond).toInt() } ?: 0,
                durationSec = lap.totalTimeSec?.let { Math.round(it).toInt() } ?: 0,
                distanceM = lapDistance(lap) ?: 0.0,
                trigger = lap.trigger,
                workoutStepIndex = null,
                intensityActive = lap.intensity?.let { it == "Active" },
            )
        }

        val lapTime = activity.laps.sumOf { it.totalTimeSec ?: 0.0 }
        val elapsed = samples.lastOrNull()?.offsetSec ?: 0
        val distance = activity.laps.mapNotNull { lapDistance(it) }.takeIf { it.isNotEmpty() }?.sum()
            ?: samples.lastOrNull { it.distanceM != null }?.distanceM ?: 0.0
        val hrLaps = activity.laps.filter { it.avgHr != null && (it.totalTimeSec ?: 0.0) > 0 }
        val avgHr = if (hrLaps.isNotEmpty()) {
            Math.round(hrLaps.sumOf { it.avgHr!! * it.totalTimeSec!! } / hrLaps.sumOf { it.totalTimeSec!! }).toInt()
        } else {
            samples.mapNotNull { it.hr }.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() }
        }
        val maxHr = activity.laps.mapNotNull { it.maxHr }.maxOrNull() ?: samples.mapNotNull { it.hr }.maxOrNull()
        val cadenceLaps = activity.laps.filter { it.avgCadence != null && (it.totalTimeSec ?: 0.0) > 0 }
        val cadence = samples.mapNotNull { it.cadenceSpm }.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() }
            ?: cadenceLaps.takeIf { it.isNotEmpty() }?.let { laps ->
                Math.round(laps.sumOf { it.avgCadence!! * cadenceFactor * it.totalTimeSec!! } / laps.sumOf { it.totalTimeSec!! }).toInt()
            }
        val elevation = ActivityMath.elevation(samples.mapNotNull { it.altitudeM })

        return ParsedActivity(
            fileType = ActivityFileType.TCX,
            start = start,
            device = activity.device,
            durationSec = maxOf(elapsed, Math.round(lapTime).toInt()),
            movingTimeSec = if (lapTime > 0) Math.round(lapTime).toInt() else null,
            distanceM = distance,
            avgHr = avgHr,
            maxHr = maxHr,
            cadenceSpm = cadence,
            elevationGainM = elevation?.first,
            elevationLossM = elevation?.second,
            aerobicEffect = null,
            anaerobicEffect = null,
            effort = null,
            feel = null,
            laps = laps,
            samples = samples,
        )
    }

    /** The lap's distance, or its average speed (LX/AvgSpeed) times its time when the lap has no DistanceMeters. */
    private fun lapDistance(lap: Lap): Double? =
        lap.distanceM ?: lap.avgSpeedMps?.let { speed -> lap.totalTimeSec?.let { speed * it } }

    /** Speed from the distance and time to the previous trackpoint, when the file has no TPX/Speed. */
    private fun derivedSpeed(points: List<Trackpoint>, i: Int): Double? {
        if (i == 0) return null
        val previous = points[i - 1]
        val distance = points[i].distanceM ?: return null
        val previousDistance = previous.distanceM ?: return null
        val seconds = points[i].time!!.epochSecond - previous.time!!.epochSecond
        if (seconds <= 0) return null
        return maxOf(0.0, distance - previousDistance) / seconds
    }
}
