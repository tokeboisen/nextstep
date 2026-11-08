package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.EASY_LONG
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.GREY_ZONE
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.GREY_ZONE_STEADY
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.LT1_CEILING
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.OVER_LT2
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.RECOVERY
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.SHORT_THRESHOLD_PIECES
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.SUB_THRESHOLD
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName.THRESHOLD
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * Feature-002, the rules for CMD-04 "Calculate athlete zones" (AGG-04) and the default values in CMD-01: zones as
 * percentages of LT HR, whole beats without gaps or overlaps (B7), paces relative to LT pace (B8), Garmin zones and
 * default max HR (B9). Paces are seconds per km.
 */
class AthleteZonesTest {

    private fun hr(zones: CalculatedZones, zone: ZoneName) = zones.zones.single { it.zone == zone }.hr

    private fun pace(zones: CalculatedZones, zone: ZoneName) = zones.zones.single { it.zone == zone }.pace

    // Scenario: The zones are calculated from LT HR (SVC-01, CMD-04)
    @Test
    fun `LT HR 169 gives Easy-long 130–145 and Threshold 162–169 - CMD-04`() {
        val zones = AthleteZones.calculate(ltHr = 169, ltPace = 269, maxHr = 189)

        assertEquals(HrRange(130, 145), hr(zones, EASY_LONG))
        assertEquals(HrRange(162, 169), hr(zones, THRESHOLD))
    }

    // Athlete-zones.md for LT HR 169, LT pace 4:29 and max HR 189. The differences from the file are in the README.
    @Test
    fun `The zones for LT HR 169, LT pace 4-29 and max HR 189 - CMD-04`() {
        val zones = AthleteZones.calculate(ltHr = 169, ltPace = 269, maxHr = 189)

        assertEquals(
            listOf(
                Zone(RECOVERY, HrRange(null, 129), PaceRange(374, null)),
                Zone(EASY_LONG, HrRange(130, 145), PaceRange(329, 359)),
                Zone(GREY_ZONE, HrRange(146, 149), null),
                Zone(LT1_CEILING, HrRange(150, 155), null),
                Zone(GREY_ZONE_STEADY, HrRange(156, 158), null),
                Zone(SUB_THRESHOLD, HrRange(159, 164), PaceRange(274, 279)),
                Zone(THRESHOLD, HrRange(162, 169), PaceRange(264, 274)),
                Zone(SHORT_THRESHOLD_PIECES, null, PaceRange(254, 259)),
                Zone(OVER_LT2, HrRange(170, null), PaceRange(null, 254)),
            ),
            zones.zones,
        )
    }

    // Rule: "The Garmin HR zones are set from the zones ... Z5 Over LT2 up to max HR" (CMD-04)
    @Test
    fun `The Garmin zones are set from the zones, and Z5 goes up to max HR - CMD-04`() {
        val zones = AthleteZones.calculate(ltHr = 169, ltPace = 269, maxHr = 189)

        assertEquals(
            listOf(
                GarminZone(GarminZoneName.Z1, listOf(RECOVERY), HrRange(null, 129)),
                GarminZone(GarminZoneName.Z2, listOf(EASY_LONG), HrRange(130, 145)),
                GarminZone(GarminZoneName.Z3, listOf(GREY_ZONE, LT1_CEILING, GREY_ZONE_STEADY), HrRange(146, 158)),
                GarminZone(GarminZoneName.Z4, listOf(SUB_THRESHOLD, THRESHOLD), HrRange(159, 169)),
                GarminZone(GarminZoneName.Z5, listOf(OVER_LT2), HrRange(170, 189)),
            ),
            zones.garminZones,
        )
    }

    // Rule B7: "HR is always a whole number greater than 0. Zone limits are rounded to the nearest whole beat, and the
    // zones follow each other without gaps or overlaps." Sub-threshold and Threshold overlap by the rule's percentages.
    @Test
    fun `HR zones are whole beats above 0 and follow each other without gaps or overlaps - CMD-04, AGG-04`() {
        for (ltHr in 94..230) {
            val zones = AthleteZones.calculate(ltHr = ltHr, ltPace = 269, maxHr = ltHr + 20)
            val chain = listOf(RECOVERY, EASY_LONG, GREY_ZONE, LT1_CEILING, GREY_ZONE_STEADY, SUB_THRESHOLD).map { checkNotNull(hr(zones, it)) }
            for ((lower, upper) in chain.zipWithNext()) {
                assertEquals(checkNotNull(lower.to) + 1, upper.from, "LT HR $ltHr: $lower → $upper")
            }
            val threshold = checkNotNull(hr(zones, THRESHOLD))
            assertEquals(ltHr, threshold.to)
            assertEquals(ltHr + 1, hr(zones, OVER_LT2)?.from)
            for (range in zones.zones.mapNotNull { it.hr }) {
                assertTrue((range.from ?: 1) >= 1 && (range.from ?: 1) <= (range.to ?: Int.MAX_VALUE), "LT HR $ltHr: $range")
            }
            val garmin = zones.garminZones.map { it.hr }
            for ((lower, upper) in garmin.zipWithNext()) {
                assertEquals(checkNotNull(lower.to) + 1, upper.from, "LT HR $ltHr: Garmin $lower → $upper")
            }
        }
    }

    @Test
    fun `Zone limits are rounded to the nearest whole beat - CMD-04`() {
        // LT HR 150: 77 % = 115.5 → 116, 86 % = 129 → Easy/long 116–129; 96 % = 144, 100 % = 150.
        val zones = AthleteZones.calculate(ltHr = 150, ltPace = 300, maxHr = 180)

        assertEquals(HrRange(null, 115), hr(zones, RECOVERY))
        assertEquals(HrRange(116, 129), hr(zones, EASY_LONG))
        assertEquals(HrRange(144, 150), hr(zones, THRESHOLD))
    }

    // Rule B8 and resolved question 2: paces relative to LT pace.
    @Test
    fun `Paces are set relative to LT pace - CMD-04, AGG-04`() {
        val ltPace = 300 // 5:00/km
        val zones = AthleteZones.calculate(ltHr = 160, ltPace = ltPace, maxHr = 185)

        assertEquals(PaceRange(ltPace + 105, null), pace(zones, RECOVERY), "Recovery: LT pace + 1:45/km or slower")
        assertEquals(PaceRange(ltPace + 60, ltPace + 90), pace(zones, EASY_LONG), "Easy/long: LT pace + 1:00 to + 1:30/km")
        assertEquals(PaceRange(ltPace + 5, ltPace + 10), pace(zones, SUB_THRESHOLD), "Sub-threshold: + 5–10″/km")
        assertEquals(PaceRange(ltPace - 5, ltPace + 5), pace(zones, THRESHOLD), "Threshold: ± 5″/km")
        assertEquals(PaceRange(ltPace - 15, ltPace - 10), pace(zones, SHORT_THRESHOLD_PIECES), "Short pieces: − 10–15″/km")
        assertEquals(PaceRange(null, ltPace - 15), pace(zones, OVER_LT2), "Over LT2: LT pace − 0:15/km or faster")
        assertEquals(null, pace(zones, GREY_ZONE))
        assertEquals(null, pace(zones, LT1_CEILING))
        assertEquals(null, pace(zones, GREY_ZONE_STEADY))
    }

    // Rule B9 and resolved question 1: default max HR = 208 − 0.7 × age; estimated LT HR = 89 % of max HR.
    @Test
    fun `The default max HR is 208 − 0,7 × age, and the estimated LT HR is 89 percent of max HR - CMD-01`() {
        assertEquals(174, AthleteZones.defaultMaxHr(48)) // 174.4
        assertEquals(177, AthleteZones.defaultMaxHr(45)) // 176.5 → nearest whole beat
        assertEquals(155, AthleteZones.estimatedLtHr(174)) // 154.86
        assertEquals(168, AthleteZones.estimatedLtHr(189)) // 168.21
        assertEquals(360, AthleteZones.ESTIMATED_LT_PACE) // 6:00/km
    }

    // Feature-001: "Age is not stored. It is always calculated from Birthdate".
    @Test
    fun `The predefined athlete's age is calculated from the birthdate 23 March 1978`() {
        assertEquals(48, Athletes.PREDEFINED.age(LocalDate.of(2026, 10, 31)))
        assertEquals(47, Athletes.PREDEFINED.age(LocalDate.of(2026, 3, 22)))
        assertEquals(48, Athletes.PREDEFINED.age(LocalDate.of(2026, 3, 23)))
    }

    @Test
    fun `Max HR at or below LT HR gives no Garmin zone Z5 and is rejected - CMD-04`() {
        val e = assertFailsWith<InvalidZonesException> { AthleteZones.calculate(ltHr = 169, ltPace = 269, maxHr = 169) }
        assertEquals("Max HR must be higher than LT HR, because Garmin zone Z5 goes from LT HR up to max HR.", e.message)
        assertEquals(HrRange(170, 170), AthleteZones.calculate(ltHr = 169, ltPace = 269, maxHr = 170).garminZones.last().hr)
    }

    @Test
    fun `An LT HR too low for zones of whole beats is rejected - CMD-04`() {
        val e = assertFailsWith<InvalidZonesException> { AthleteZones.calculate(ltHr = 93, ltPace = 269, maxHr = 189) }
        assertEquals("LT HR is too low to give zones of whole beats without gaps or overlaps.", e.message)
        assertFailsWith<InvalidZonesException> { AthleteZones.calculate(ltHr = 1, ltPace = 269, maxHr = 189) }
    }

    @Test
    fun `An LT pace that gives an Over LT2 pace of 0 or less is rejected - CMD-04`() {
        val e = assertFailsWith<InvalidZonesException> { AthleteZones.calculate(ltHr = 169, ltPace = 15, maxHr = 189) }
        assertEquals("LT pace must be slower than 0:15 per km, because Over LT2 is LT pace − 0:15/km.", e.message)
        assertEquals(PaceRange(null, 1), AthleteZones.calculate(ltHr = 169, ltPace = 16, maxHr = 189).zones.last().pace)
    }
}
