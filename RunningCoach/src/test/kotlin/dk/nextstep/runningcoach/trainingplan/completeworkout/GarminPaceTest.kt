package dk.nextstep.runningcoach.trainingplan.completeworkout

import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** Feature-004, the rule about the Garmin interval for a pace that is the target (VIEW-01). */
class GarminPaceTest {

    @Test
    fun `A single pace gives the Garmin interval plus minus 5 seconds`() {
        assertEquals("4:25–4:35", GarminPace.interval("4:30"))
        assertEquals("3:55–4:05", GarminPace.interval("4:00"))
    }

    @Test
    fun `A pace range gives the Garmin interval minus 2 seconds at the start and plus 2 at the end`() {
        assertEquals("4:38–4:47", GarminPace.interval("4:40–4:45"))
        assertEquals("5:28–5:52", GarminPace.interval("5:30–5:50"))
    }

    @Test
    fun `A pace given as text has no Garmin interval`() {
        assertEquals(null, GarminPace.interval("Walk/stand"))
        assertEquals(null, GarminPace.interval("<4:14 – near max"))
    }
}
