package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import java.math.BigDecimal
import java.math.RoundingMode

// Bounded context Athlete Profile, use case "Manage athlete running profile":
// ProducktOwner/features/Feature-002-manage-athlete-running-profile.md

/** The zones in AGG-04 in the order VIEW-01 shows them. */
enum class ZoneName {
    RECOVERY,
    EASY_LONG,

    /** Not a target zone. */
    GREY_ZONE,
    LT1_CEILING,

    /** Not a target zone. */
    GREY_ZONE_STEADY,
    SUB_THRESHOLD,
    THRESHOLD,

    /** Pace only (resolved question 2: "short pieces −10–15″/km"); the heart rate does not reach LT HR. */
    SHORT_THRESHOLD_PIECES,
    OVER_LT2,
}

enum class GarminZoneName { Z1, Z2, Z3, Z4, Z5 }

/** Heart rate range in whole beats, both limits included. [from] = null: "under"; [to] = null: "over". */
data class HrRange(val from: Int?, val to: Int?)

/**
 * Pace range in seconds per km. [fastest] = null: "<slowest> or faster"; [slowest] = null:
 * "<fastest> or slower".
 */
data class PaceRange(val fastest: Int?, val slowest: Int?)

/** AGG-04 "Zones": Zone, HR and Pace. A zone without heart rate or pace has null. */
data class Zone(val zone: ZoneName, val hr: HrRange?, val pace: PaceRange?)

/** A Garmin heart rate zone and the zones it covers. Z5 goes up to max HR. */
data class GarminZone(val zone: GarminZoneName, val zones: List<ZoneName>, val hr: HrRange)

data class CalculatedZones(val zones: List<Zone>, val garminZones: List<GarminZone>)

/** The percentage limits of LT HR from the rule. [from] = null: "under [to] %"; [to] = null: "over [from] %". */
data class LtHrPercent(val from: Int?, val to: Int?)

/** LT HR and LT pace cannot give zones that follow the rules. [message] is shown to the athlete. */
class InvalidZonesException(message: String) : RuntimeException(message)

/**
 * The calculations behind CMD-04 "Calculate athlete zones" and the default values in CMD-01. Pure calculation without state.
 */
object AthleteZones {

    /** The rule "The HR zones are calculated as percentages of LT HR" (SVC-01, CMD-04). */
    val LT_HR_PERCENT: Map<ZoneName, LtHrPercent> = mapOf(
        ZoneName.RECOVERY to LtHrPercent(null, 77),
        ZoneName.EASY_LONG to LtHrPercent(77, 86),
        ZoneName.GREY_ZONE to LtHrPercent(86, 88),
        ZoneName.LT1_CEILING to LtHrPercent(89, 92),
        ZoneName.GREY_ZONE_STEADY to LtHrPercent(92, 93),
        ZoneName.SUB_THRESHOLD to LtHrPercent(94, 97),
        ZoneName.THRESHOLD to LtHrPercent(96, 100),
        ZoneName.OVER_LT2 to LtHrPercent(100, null),
    )

    /**
     * The zones that follow each other without gaps or overlaps (the rule about whole beats, B7). Sub-threshold (94–97 %)
     * and Threshold (96–100 %) overlap by the rule's own percentages and the scenario "Threshold 162–169"; therefore
     * Threshold stands outside the chain and is followed by Over LT2.
     */
    private val HR_CHAIN = listOf(
        ZoneName.RECOVERY to ZoneName.EASY_LONG,
        ZoneName.EASY_LONG to ZoneName.GREY_ZONE,
        ZoneName.GREY_ZONE to ZoneName.LT1_CEILING,
        ZoneName.LT1_CEILING to ZoneName.GREY_ZONE_STEADY,
        ZoneName.GREY_ZONE_STEADY to ZoneName.SUB_THRESHOLD,
        ZoneName.THRESHOLD to ZoneName.OVER_LT2,
    )

    /** LT pace when the athlete does not know their LT (CMD-01): 6:00/km. */
    const val ESTIMATED_LT_PACE = 360

    /** Default max HR = 208 − 0.7 × age (Tanaka), rounded to the nearest whole beat (B9, resolved question 1). */
    fun defaultMaxHr(age: Int): Int = BigDecimal(208).subtract(BigDecimal("0.7").multiply(BigDecimal(age))).wholeBeats()

    /** Estimated LT HR = 89 % of max HR, rounded to the nearest whole beat (resolved question 1). */
    fun estimatedLtHr(maxHr: Int): Int = percentOf(maxHr, 89)

    /**
     * CMD-04 "Calculate athlete zones" (AGG-04):
     *
     * - Heart rate: each limit is the percentage of LT HR rounded to the nearest whole beat. "Under 77 %" ends the beat
     *   before 77 %, and "over 100 %" begins the beat after LT HR. The zones follow each other without gaps or overlaps:
     *   if two neighbouring zones share a limit (86 % and 92 %), the beat belongs to the lower zone, and the next begins
     *   the beat after; if there is a gap between two zones (88→89 % and 93→94 %), the lower zone goes up to the beat
     *   before the next. Sub-threshold and Threshold overlap by the rule's percentages.
     * - Pace: Recovery LT pace + 1:45 or slower, Easy/long + 1:00 to + 1:30, Sub-threshold + 5–10″,
     *   Threshold ± 5″, short threshold pieces − 10–15″ and Over LT2 − 0:15 or faster (B8, resolved
     *   question 2). Grey zones and LT1 ceiling have no pace.
     * - Garmin: Z1 Recovery, Z2 Easy/long, Z3 both grey zones and LT1 ceiling, Z4 Sub-threshold and Threshold,
     *   Z5 Over LT2 up to max HR.
     *
     * Throws [InvalidZonesException] if the values cannot give zones of whole beats above 0 without gaps and
     * overlaps, a Z5 with at least one beat, or paces above 0.
     */
    fun calculate(ltHr: Int, ltPace: Int, maxHr: Int): CalculatedZones {
        require(ltHr > 0 && ltPace > 0 && maxHr > 0)
        val hr = hrZones(ltHr)
        if (maxHr <= ltHr) {
            throw InvalidZonesException("Max HR must be higher than LT HR, because Garmin zone Z5 goes from LT HR up to max HR.")
        }
        if (ltPace - 15 < 1) {
            throw InvalidZonesException("LT pace must be slower than 0:15 per km, because Over LT2 is LT pace − 0:15/km.")
        }
        fun pace(fastest: Int?, slowest: Int?) = PaceRange(fastest?.let { ltPace + it }, slowest?.let { ltPace + it })
        val zones = listOf(
            Zone(ZoneName.RECOVERY, hr.getValue(ZoneName.RECOVERY), pace(105, null)),
            Zone(ZoneName.EASY_LONG, hr.getValue(ZoneName.EASY_LONG), pace(60, 90)),
            Zone(ZoneName.GREY_ZONE, hr.getValue(ZoneName.GREY_ZONE), null),
            Zone(ZoneName.LT1_CEILING, hr.getValue(ZoneName.LT1_CEILING), null),
            Zone(ZoneName.GREY_ZONE_STEADY, hr.getValue(ZoneName.GREY_ZONE_STEADY), null),
            Zone(ZoneName.SUB_THRESHOLD, hr.getValue(ZoneName.SUB_THRESHOLD), pace(5, 10)),
            Zone(ZoneName.THRESHOLD, hr.getValue(ZoneName.THRESHOLD), pace(-5, 5)),
            Zone(ZoneName.SHORT_THRESHOLD_PIECES, null, pace(-15, -10)),
            Zone(ZoneName.OVER_LT2, hr.getValue(ZoneName.OVER_LT2), pace(null, -15)),
        )
        fun from(zone: ZoneName) = checkNotNull(hr.getValue(zone).from)
        fun to(zone: ZoneName) = checkNotNull(hr.getValue(zone).to)
        val garminZones = listOf(
            GarminZone(GarminZoneName.Z1, listOf(ZoneName.RECOVERY), HrRange(null, to(ZoneName.RECOVERY))),
            GarminZone(GarminZoneName.Z2, listOf(ZoneName.EASY_LONG), HrRange(from(ZoneName.EASY_LONG), to(ZoneName.EASY_LONG))),
            GarminZone(
                GarminZoneName.Z3,
                listOf(ZoneName.GREY_ZONE, ZoneName.LT1_CEILING, ZoneName.GREY_ZONE_STEADY),
                HrRange(from(ZoneName.GREY_ZONE), to(ZoneName.GREY_ZONE_STEADY)),
            ),
            GarminZone(
                GarminZoneName.Z4,
                listOf(ZoneName.SUB_THRESHOLD, ZoneName.THRESHOLD),
                HrRange(from(ZoneName.SUB_THRESHOLD), to(ZoneName.THRESHOLD)),
            ),
            GarminZone(GarminZoneName.Z5, listOf(ZoneName.OVER_LT2), HrRange(from(ZoneName.OVER_LT2), maxHr)),
        )
        return CalculatedZones(zones, garminZones)
    }

    private fun hrZones(ltHr: Int): Map<ZoneName, HrRange> {
        val limits = LT_HR_PERCENT.mapValues { (zone, percent) ->
            intArrayOf(
                when {
                    percent.from == null -> 0
                    zone == ZoneName.OVER_LT2 -> percentOf(ltHr, percent.from) + 1
                    else -> percentOf(ltHr, percent.from)
                },
                when {
                    percent.to == null -> Int.MAX_VALUE
                    zone == ZoneName.RECOVERY -> percentOf(ltHr, percent.to) - 1
                    else -> percentOf(ltHr, percent.to)
                },
            )
        }
        for ((lower, upper) in HR_CHAIN) {
            val low = limits.getValue(lower)
            val up = limits.getValue(upper)
            if (up[0] <= low[1]) {
                up[0] = low[1] + 1
            } else if (up[0] > low[1] + 1) {
                low[1] = up[0] - 1
            }
        }
        val tooLow = limits.values.any { (from, to) -> to < 1 || from > to }
        if (tooLow) {
            throw InvalidZonesException("LT HR is too low to give zones of whole beats without gaps or overlaps.")
        }
        return limits.mapValues { (_, l) -> HrRange(l[0].takeIf { it > 0 }, l[1].takeIf { it != Int.MAX_VALUE }) }
    }

    private fun percentOf(hr: Int, percent: Int): Int = BigDecimal(hr).multiply(BigDecimal(percent)).movePointLeft(2).wholeBeats()

    private fun BigDecimal.wholeBeats(): Int = setScale(0, RoundingMode.HALF_UP).intValueExact()
}
