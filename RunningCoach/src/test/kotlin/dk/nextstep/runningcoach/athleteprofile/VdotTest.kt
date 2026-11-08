package dk.nextstep.runningcoach.athleteprofile

import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * VDOT-formlen fra Feature-007 "Approve LT after race" (CMD-02), som både Feature-007 og Feature-006 bruger:
 * LT pace ud fra et løbsresultat (Feature-007) og den forudsagte tid ud fra LT pace (Feature-006, B12). LT pace er
 * sekunder pr. km.
 */
class VdotTest {

    // Feature-006, regel B12: "The predicted time from the current LT pace is the time that gives that LT pace with the VDOT
    // formula in Approve LT after race (Feature-007), rounded to whole seconds."
    @Test
    fun `The predicted time from LT pace 4-31 is 21-14 for 5 km, rounded to whole seconds - Feature-006 VIEW-01`() {
        assertEquals(1274, Vdot.predictedTime(ltPace = 271, km = 5.0))
    }

    @Test
    fun `The predicted time follows the distance - One mile, 5 km, 10 km, Half marathon and a distance in km - Feature-006`() {
        assertEquals(371, Vdot.predictedTime(269, 1.609344))
        assertEquals(1264, Vdot.predictedTime(269, 5.0))
        assertEquals(2622, Vdot.predictedTime(269, 10.0))
        assertEquals(5809, Vdot.predictedTime(269, 21.0975))
        assertEquals(1951, Vdot.predictedTime(271, 7.5))
        assertEquals(1719, Vdot.predictedTime(360, 5.0))
    }

    // Feature-007, Scenario "LT pace is estimated from the result": 5 km in 21:15 gives LT pace 4:31. Den forudsagte tid
    // for 5 km med LT pace 4:31 går den anden vej og skal ligge inden for afrundingen af LT pace til hele sekunder.
    @Test
    fun `The predicted time is the inverse of the LT estimate in Feature-007 - 5 km in 21-15 gives LT pace 4-31`() {
        val ltPace = Vdot.ltPace(meters = 5000.0, minutes = 21.25)

        assertEquals(271, ltPace)
        assertTrue(abs(Vdot.predictedTime(271, 5.0) - 1275) <= 1)
    }

    // Feature-007, reglen for CMD-02: "LT pace is the pace whose VO2 is 88 % of VDOT (solve the VO2 equation for v)" og
    // "Proposed LT pace is rounded to whole seconds per km".
    @Test
    fun `LT pace is the pace whose VO2 is 88 percent of VDOT, rounded to whole seconds per km - Feature-007 CMD-02`() {
        val vdot = Vdot.vdot(meters = 10_000.0, minutes = 44.0)
        val velocity = Vdot.ltVelocity(meters = 10_000.0, minutes = 44.0)

        assertTrue(abs(Vdot.vo2(velocity) - 0.88 * vdot) < 1e-9)
        assertEquals(Math.round(60_000.0 / velocity).toInt(), Vdot.ltPace(10_000.0, 44.0))
        assertEquals(271, Vdot.ltPace(10_000.0, 44.0))
        assertEquals(272, Vdot.ltPace(1609.344, 6.0 + 15.0 / 60))
        assertEquals(265, Vdot.ltPace(21_097.5, 95.0 + 20.0 / 60))
    }

    @Test
    fun `A finishing time too slow to give a positive speed gives no LT pace - Feature-007 CMD-02`() {
        assertNull(Vdot.ltPace(meters = 1609.344, minutes = 1_000_000.0))
    }
}
