package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.nio.file.Files
import java.time.Instant
import kotlin.io.path.absolutePathString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Feature-004 CMD-05 "Complete with activity file" and AGG-05 "Completed activity": reading a TCX file.
class TcxReaderTest {
    private val now: Instant = Instant.parse("2026-11-18T12:00:00Z")
    private val run = SyntheticRuns.constant(1200, 3.0, 150).mapIndexed { i, s -> s.copy(altitudeM = 10.0 + i / 100.0) }

    private fun read(xml: String) = ActivityFiles.read(xml.toByteArray(), now)

    @Test
    fun `a TCX file with Garmin's extensions gives speed and run cadence`() {
        val activity = read(SyntheticRuns.tcx(run))

        assertEquals(ActivityFileType.TCX, activity.fileType)
        assertEquals(SyntheticRuns.START, activity.start)
        assertEquals("Forerunner 965", activity.device)
        assertEquals(3600.0, activity.distanceM, 0.01)
        assertEquals(1200, activity.durationSec)
        assertEquals(1200, activity.movingTimeSec)
        assertEquals(150, activity.avgHr)
        assertEquals(150, activity.maxHr)
        assertEquals(172, activity.cadenceSpm, "RunCadence 86 strides/min is 172 steps/min")
        assertEquals(12, activity.elevationGainM)
        assertEquals(0, activity.elevationLossM)
        assertNull(activity.effort)
        assertNull(activity.feel)
        assertEquals(4, activity.laps.size)
        assertEquals(ActivityLap(0, 334, 1002.0, "Distance", null, true), activity.laps.first())

        val sample = activity.samples[9]
        assertEquals(10, sample.offsetSec)
        assertEquals(3.0, sample.speedMps)
        assertEquals(30.0, sample.distanceM)
        assertEquals(150, sample.hr)
        assertEquals(172, sample.cadenceSpm)
    }

    @Test
    fun `a TCX file without extensions uses Cadence and derives speed from distance and time`() {
        val activity = read(SyntheticRuns.tcx(run, extensions = false))

        assertEquals(172, activity.cadenceSpm)
        assertNull(activity.samples.first().speedMps)
        assertEquals(3.0, activity.samples[5].speedMps!!, 0.0001)
        assertEquals(172, activity.samples[5].cadenceSpm)
    }

    @Test
    fun `a TCX file has no running dynamics`() {
        val activity = read(SyntheticRuns.tcx(run))
        assertTrue(activity.samples.all {
            it.strideLengthM == null && it.groundContactMs == null && it.groundContactBalancePct == null &&
                it.verticalOscillationCm == null && it.verticalRatioPct == null
        })
    }

    @Test
    fun `positions, notes and the unit id are not read`() {
        val text = read(SyntheticRuns.tcx(run)).toString()
        assertTrue("55.6718273" !in text && "12.5691827" !in text)
        assertTrue("A private note" !in text)
        assertTrue("3456789012" !in text)
    }

    @Test
    fun `a TCX file of a bike ride is rejected`() {
        val e = assertFailsWith<InvalidActivityFileException> { read(SyntheticRuns.tcx(run, sport = "Biking")) }
        assertEquals("Only a run can complete a workout.", e.message)
    }

    @Test
    fun `a TCX file with two activities is rejected`() {
        val e = assertFailsWith<InvalidActivityFileException> { read(SyntheticRuns.tcx(run, activities = 2)) }
        assertEquals("The file must hold one run.", e.message)
    }

    @Test
    fun `broken XML is rejected`() {
        val xml = SyntheticRuns.tcx(run)
        val e = assertFailsWith<InvalidActivityFileException> { read(xml.substring(0, xml.length / 2)) }
        assertEquals("The file could not be read. Upload a FIT or TCX file from Garmin.", e.message)
    }

    @Test
    fun `an XXE attempt does not read files`() {
        val secret = Files.createTempFile("secret", ".txt")
        try {
            Files.writeString(secret, "TOP-SECRET-CONTENT")
            val xml = SyntheticRuns.tcx(run)
                .replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE TrainingCenterDatabase [<!ENTITY xxe SYSTEM \"file://${secret.absolutePathString()}\">]>")
                .replace("<Name>Forerunner 965</Name>", "<Name>&xxe;</Name>")

            val result = runCatching { read(xml) }

            result.exceptionOrNull()?.let { assertTrue(it is InvalidActivityFileException, "rejected as unreadable, was $it") }
            result.getOrNull()?.let { assertTrue("TOP-SECRET-CONTENT" !in it.toString()) }
        } finally {
            Files.deleteIfExists(secret)
        }
    }
}
