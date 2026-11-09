package dk.nextstep.runningcoach.trainingplan.completeworkout

import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** Feature-004, the rule about the pace range for a pace that is the target (VIEW-01). */
class PaceRangeTest {

    @Test
    fun `A single pace gives the pace range plus minus 5 seconds`() {
        assertEquals("4:25–4:35", PaceRange.interval("4:30"))
        assertEquals("3:55–4:05", PaceRange.interval("4:00"))
    }

    @Test
    fun `A pace range gives the pace range minus 2 seconds at the start and plus 2 at the end`() {
        assertEquals("4:38–4:47", PaceRange.interval("4:40–4:45"))
        assertEquals("5:28–5:52", PaceRange.interval("5:30–5:50"))
    }

    @Test
    fun `A pace given as text has no pace range`() {
        assertEquals(null, PaceRange.interval("Walk/stand"))
        assertEquals(null, PaceRange.interval("<4:14 – near max"))
    }
}
