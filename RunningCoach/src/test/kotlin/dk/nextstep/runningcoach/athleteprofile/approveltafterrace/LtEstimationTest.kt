package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/**
 * Feature-007 "Approve LT after race", the rules for CMD-02 "Estimate LT" (section 7): LT pace with VDOT, LT HR only from
 * 10 km and half marathon, and rounding to whole seconds and whole beats. Times are seconds, LT pace seconds per km.
 */
class LtEstimationTest {

    private fun race(distance: GoalDistance, distanceInKm: BigDecimal? = null) = RaceReference(distance, distanceInKm, LocalDate.of(2027, 1, 23))

    // Scenario "LT pace is estimated from the result": 5 km in 21:15 gives LT pace 4:31 and no LT HR.
    @Test
    fun `LT pace is estimated from the result - 5 km in 21-15 gives LT pace 4-31 and no LT HR - CMD-02`() {
        assertEquals(LtEstimate(ltHr = null, ltPace = 271), LtEstimation.estimate(race(GoalDistance.FIVE_KM), 1275, averageHr = null))
    }

    // Rule: "LT HR is only proposed from a 10 km race (LT HR = average HR) or a half marathon (LT HR = average HR / 0.96).
    // One mile and 5 km are run above LT, so they do not change LT HR. Without an average HR the proposal has LT pace only."
    @Test
    fun `LT HR is only proposed from a 10 km race or a half marathon, and without an average HR the proposal has LT pace only - CMD-02`() {
        assertEquals(LtEstimate(ltHr = 172, ltPace = 271), LtEstimation.estimate(race(GoalDistance.TEN_KM), 2640, averageHr = 172))
        assertEquals(LtEstimate(ltHr = 179, ltPace = 265), LtEstimation.estimate(race(GoalDistance.HALF_MARATHON), 5720, averageHr = 172))
        assertEquals(LtEstimate(ltHr = null, ltPace = 272), LtEstimation.estimate(race(GoalDistance.ONE_MILE), 375, averageHr = 185))
        assertEquals(LtEstimate(ltHr = null, ltPace = 271), LtEstimation.estimate(race(GoalDistance.FIVE_KM), 1275, averageHr = 180))
        assertEquals(LtEstimate(ltHr = null, ltPace = 271), LtEstimation.estimate(race(GoalDistance.TEN_KM), 2640, averageHr = null))
        assertEquals(LtEstimate(ltHr = null, ltPace = 265), LtEstimation.estimate(race(GoalDistance.HALF_MARATHON), 5720, averageHr = null))
    }

    // The primary goal can be a distance in km (Feature-006). The rule only mentions 10 km and half marathon, so it gives LT pace only.
    @Test
    fun `A primary goal with a distance in km gives LT pace only - CMD-02`() {
        assertEquals(LtEstimate(ltHr = null, ltPace = 275), LtEstimation.estimate(race(GoalDistance.DISTANCE_IN_KM, BigDecimal("7.5")), 1980, averageHr = 170))
        assertEquals(LtEstimate(ltHr = null, ltPace = 271), LtEstimation.estimate(race(GoalDistance.DISTANCE_IN_KM, BigDecimal(10)), 2640, averageHr = 172))
        // Feature-007: a race longer than a marathon (the Ultra group) gives no LT proposal.
        assertEquals(null, LtEstimation.estimate(race(GoalDistance.DISTANCE_IN_KM, BigDecimal(100)), 36000, averageHr = 140))
    }

    // Rule: "Proposed LT pace is rounded to whole seconds per km and proposed LT HR to whole beats."
    @Test
    fun `Proposed LT pace is rounded to whole seconds per km and proposed LT HR to whole beats - CMD-02, AGG-02`() {
        // 160 / 0.96 = 166.67 → 167; 172 / 0.96 = 179.17 → 179; 168 / 0.96 = 175 exactly.
        assertEquals(167, LtEstimation.ltHr(GoalDistance.HALF_MARATHON, 160))
        assertEquals(179, LtEstimation.ltHr(GoalDistance.HALF_MARATHON, 172))
        assertEquals(175, LtEstimation.ltHr(GoalDistance.HALF_MARATHON, 168))
        // 5 km in 21:15 gives 271.13 s/km → 271; One mile in 6:15 gives 271.79 s/km → 272.
        assertEquals(271, LtEstimation.estimate(race(GoalDistance.FIVE_KM), 1275, null)?.ltPace)
        assertEquals(272, LtEstimation.estimate(race(GoalDistance.ONE_MILE), 375, null)?.ltPace)
    }

    @Test
    fun `A finishing time too slow to give an LT pace gives no estimate - CMD-02`() {
        assertNull(LtEstimation.estimate(race(GoalDistance.ONE_MILE), 2_000_000_000, null))
    }
}
