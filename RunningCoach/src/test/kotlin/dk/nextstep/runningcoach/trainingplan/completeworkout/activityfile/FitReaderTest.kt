package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Feature-004 CMD-05 "Complete with activity file" and AGG-05 "Completed activity": reading a FIT file.
class FitReaderTest {
    private val now: Instant = Instant.parse("2026-11-18T12:00:00Z")
    private val run = SyntheticRuns.constant(1200, 3.0, 150)

    private fun read(bytes: ByteArray) = ActivityFiles.read(bytes, now)

    @Test
    fun `the summary fields of the session are read in AGG-05's units`() {
        val activity = read(SyntheticRuns.fit(run))

        assertEquals(ActivityFileType.FIT, activity.fileType)
        assertEquals(SyntheticRuns.START, activity.start)
        assertEquals("Forerunner 965", activity.device)
        assertEquals(1200, activity.durationSec)
        assertEquals(1195, activity.movingTimeSec)
        assertEquals(3600.0, activity.distanceM, 0.01)
        assertEquals(150, activity.avgHr)
        assertEquals(150, activity.maxHr)
        assertEquals(175, activity.cadenceSpm, "87.5 strides/min is 175 steps/min")
        assertEquals(12, activity.elevationGainM)
        assertEquals(11, activity.elevationLossM)
        assertEquals(3.1, activity.aerobicEffect)
        assertEquals(0.8, activity.anaerobicEffect)
    }

    @Test
    fun `Effort is workout_rpe divided by 10 and Feel is workout_feel`() {
        val rated = read(SyntheticRuns.fit(run, feel = 75, rpe = 40))
        assertEquals(4, rated.effort)
        assertEquals(75, rated.feel)

        val unrated = read(SyntheticRuns.fit(run, feel = null, rpe = null))
        assertNull(unrated.effort)
        assertNull(unrated.feel)
    }

    @Test
    fun `records become samples per second with running dynamics converted`() {
        val activity = read(SyntheticRuns.fit(run))

        assertEquals(1200, activity.samples.size)
        val sample = activity.samples[10]
        assertEquals(10, sample.offsetSec)
        assertEquals(30.0, sample.distanceM!!, 0.001)
        assertEquals(3.0, sample.speedMps)
        assertEquals(150, sample.hr)
        assertEquals(175, sample.cadenceSpm)
        assertEquals(10.0, sample.altitudeM!!, 0.001)
        assertEquals(1.18, sample.strideLengthM!!, 0.0001, "step_length 11800 (mm × 10) is 1.18 m")
        assertEquals(245.0, sample.groundContactMs!!, 0.0001, "stance_time 2450 (ms × 10) is 245 ms")
        assertEquals(49.8, sample.groundContactBalancePct!!, 0.0001)
        assertEquals(9.5, sample.verticalOscillationCm!!, 0.0001, "vertical_oscillation 950 (mm × 10) is 9.5 cm")
        assertEquals(8.12, sample.verticalRatioPct!!, 0.0001)
    }

    @Test
    fun `invalid values are left empty`() {
        val fit = FitEncoder()
        val t0 = FitEncoder.timestamp(SyntheticRuns.START)
        fit.define(0, 0, listOf(FitField(0, FitType.ENUM), FitField(1, FitType.UINT16), FitField(2, FitType.UINT16)))
        fit.data(0, 4, null, null)
        fit.define(1, 20, listOf(
            FitField(253, FitType.UINT32), FitField(3, FitType.UINT8), FitField(4, FitType.UINT8), FitField(5, FitType.UINT32),
            FitField(73, FitType.UINT32), FitField(6, FitType.UINT16), FitField(78, FitType.UINT32), FitField(85, FitType.UINT16),
        ))
        fit.data(1, t0, null, null, null, null, 2500, null, null)
        fit.define(2, 18, listOf(
            FitField(2, FitType.UINT32), FitField(5, FitType.ENUM), FitField(7, FitType.UINT32), FitField(9, FitType.UINT32),
            FitField(16, FitType.UINT8), FitField(18, FitType.UINT8), FitField(22, FitType.UINT16), FitField(24, FitType.UINT8),
            FitField(192, FitType.UINT8), FitField(193, FitType.UINT8),
        ))
        fit.data(2, t0, 1, 60_000, 15_000, null, null, null, null, null, null)

        val activity = read(fit.build())

        assertNull(activity.device)
        assertNull(activity.avgHr)
        assertNull(activity.cadenceSpm)
        assertNull(activity.aerobicEffect)
        assertNull(activity.effort)
        assertNull(activity.feel)
        assertEquals(150.0, activity.distanceM, 0.001)
        val sample = activity.samples.single()
        assertNull(sample.hr)
        assertNull(sample.cadenceSpm)
        assertNull(sample.distanceM)
        assertEquals(2.5, sample.speedMps, "speed falls back to field 6 when enhanced_speed is invalid")
        assertNull(sample.altitudeM)
        assertNull(sample.strideLengthM)
    }

    @Test
    fun `compressed timestamps and big-endian records give the same samples`() {
        val normal = read(SyntheticRuns.fit(run))
        val compressed = read(SyntheticRuns.fit(run, compressedTimestamps = true))
        val bigEndian = read(SyntheticRuns.fit(run, bigEndianRecords = true))

        assertEquals(normal.samples, compressed.samples)
        assertEquals(normal.samples, bigEndian.samples)
        assertEquals((0 until 1200).toList(), compressed.samples.map { it.offsetSec })
    }

    @Test
    fun `laps keep their trigger, step index and intensity`() {
        val laps = listOf(
            SyntheticLap(0, 600, SyntheticRuns.TRIGGER_MANUAL, workoutStepIndex = 0, intensity = 2),
            SyntheticLap(600, 600, SyntheticRuns.TRIGGER_MANUAL, workoutStepIndex = 1, intensity = 0),
        )
        val activity = read(SyntheticRuns.fit(run, laps = laps))

        assertEquals(
            listOf(
                ActivityLap(0, 600, 1800.0, "manual", 0, false),
                ActivityLap(600, 600, 1800.0, "manual", 1, true),
            ),
            activity.laps,
        )
        val auto = read(SyntheticRuns.fit(run)).laps
        assertEquals(4, auto.size)
        assertEquals("distance", auto.first().trigger)
        assertNull(auto.first().workoutStepIndex)
    }

    @Test
    fun `the device is the product name of the file, else the product number`() {
        assertEquals("Forerunner 965", read(SyntheticRuns.fit(run)).device)
        assertEquals("Watch X", read(SyntheticRuns.fit(run, productName = "Watch X")).device)
    }

    @Test
    fun `a bike ride is rejected`() {
        val e = assertFailsWith<InvalidActivityFileException> { read(SyntheticRuns.fit(run, sport = SyntheticRuns.SPORT_CYCLING)) }
        assertEquals("Only a run can complete a workout.", e.message)
    }

    @Test
    fun `a file with two sessions is rejected`() {
        val e = assertFailsWith<InvalidActivityFileException> { read(SyntheticRuns.fit(run, sessions = 2)) }
        assertEquals("The file must hold one run.", e.message)
    }

    @Test
    fun `a truncated file is rejected`() {
        val bytes = SyntheticRuns.fit(run)
        for (length in listOf(bytes.size - 3, bytes.size / 2, 20, 13)) {
            val e = assertFailsWith<InvalidActivityFileException> { read(bytes.copyOf(length)) }
            assertEquals("The file could not be read. Upload a FIT or TCX file from Garmin.", e.message)
        }
    }

    @Test
    fun `an empty or unknown file is rejected`() {
        for (bytes in listOf(ByteArray(0), "hello".toByteArray(), ByteArray(100) { 7 })) {
            val e = assertFailsWith<InvalidActivityFileException> { read(bytes) }
            assertEquals("The file could not be read. Upload a FIT or TCX file from Garmin.", e.message)
        }
    }

    @Test
    fun `a run in the future is rejected, a few minutes ahead is accepted`() {
        val e = assertFailsWith<InvalidActivityFileException> {
            read(SyntheticRuns.fit(run, start = now.plusSeconds(3600)))
        }
        assertEquals("The run starts in the future.", e.message)
        assertEquals(now.plusSeconds(120), read(SyntheticRuns.fit(run, start = now.plusSeconds(120))).start)
    }

    @Test
    fun `a file over 10 MB is rejected`() {
        val e = assertFailsWith<InvalidActivityFileException> { read(ByteArray(ActivityFiles.MAX_BYTES + 1)) }
        assertEquals("The file is larger than 10 MB.", e.message)
    }

    @Test
    fun `positions, names and serial numbers are not in the model`() {
        val activity = read(SyntheticRuns.fit(run, productName = null))
        val text = activity.toString()
        assertTrue("591827364" !in text && "129384756" !in text, "positions are never read")
        assertTrue("3456789012" !in text, "the serial number is never read")
        val fields = listOf(ParsedActivity::class, ActivitySample::class, ActivityLap::class)
            .flatMap { type -> type.java.declaredFields.map { it.name.lowercase() } }
        assertTrue(
            fields.none { field -> listOf("position", "latitude", "longitude", "serial", "name", "note").any { it in field } },
            "fields $fields",
        )
    }
}
