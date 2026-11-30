package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

// Feature-004 CMD-05: a real FIT file from the athlete's watch, read from its original place outside the repository (it
// holds GPS positions and is never committed). Skipped when the file is not there. Only aggregate facts are asserted;
// nothing from the file is printed.
class RealFitFileTest {
    private val zip: Path = Path.of(
        System.getProperty("user.home"),
        "OneDrive/Documents/Toke Boisen/The AI Work Project/Deprecated Projects/NextStep Deprecated/docs/fit/23579612055.zip",
    )

    private fun fitBytes(): ByteArray? {
        if (!Files.exists(zip)) return null
        ZipInputStream(Files.newInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: return null
                if (entry.name.endsWith(".fit", ignoreCase = true)) return input.readBytes()
            }
        }
    }

    @Test
    fun `the athlete's 3 km run with auto laps is read`() {
        val bytes = fitBytes()
        assumeTrue(bytes != null, "the real FIT file is not on this machine")

        val activity = ActivityFiles.read(bytes!!)

        assertEquals(ActivityFileType.FIT, activity.fileType)
        assertTrue(Math.abs(activity.distanceM - 3265) < 10, "distance ${activity.distanceM}")
        assertEquals(4, activity.laps.size)
        assertTrue(activity.laps.all { it.workoutStepIndex == null })
        assertEquals(7, activity.effort)
        assertEquals(50, activity.feel)
        assertEquals(159, activity.avgHr)
        assertEquals(176, activity.cadenceSpm, "avg_cadence 87 + avg_fractional_cadence 110/128 strides/min")
        assertTrue(activity.samples.size > 1300, "samples ${activity.samples.size}")
        assertTrue(activity.samples.any { it.groundContactMs != null && it.strideLengthM != null }, "running dynamics")

        val (matching, periods) = ActivityPeriods.match(activity, emptyList())
        assertEquals(PeriodMatching.THIRDS, matching)
        assertEquals(3, periods.size)
        assertTrue(periods.all { it.avgPaceSecPerKm != null && it.avgHr != null && it.groundContactMs != null })
        assertNull(periods.first().plannedStepRef)
    }
}
