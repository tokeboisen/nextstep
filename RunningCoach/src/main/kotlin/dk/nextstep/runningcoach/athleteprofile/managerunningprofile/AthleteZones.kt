package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import java.math.BigDecimal
import java.math.RoundingMode

// Bounded context Athlete Profile, use case "Manage athlete running profile":
// ProducktOwner/features/Feature-002-manage-athlete-running-profile.md

/** Zonerne i AGG-04 i den rækkefølge, VIEW-01 viser dem. */
enum class ZoneName {
    RECOVERY,
    EASY_LONG,

    /** Ikke en målzone. */
    GREY_ZONE,
    LT1_CEILING,

    /** Ikke en målzone. */
    GREY_ZONE_STEADY,
    SUB_THRESHOLD,
    THRESHOLD,

    /** Kun pace (resolved question 2: "short pieces −10–15″/km"); pulsen når ikke LT HR. */
    SHORT_THRESHOLD_PIECES,
    OVER_LT2,
}

enum class GarminZoneName { Z1, Z2, Z3, Z4, Z5 }

/** Pulsinterval i hele slag, begge grænser med. [from] = null: "under"; [to] = null: "over". */
data class HrRange(val from: Int?, val to: Int?)

/**
 * Paceinterval i sekunder pr. km. [fastest] = null: "<slowest> eller hurtigere"; [slowest] = null:
 * "<fastest> eller langsommere".
 */
data class PaceRange(val fastest: Int?, val slowest: Int?)

/** AGG-04 "Zones": Zone, HR og Pace. En zone uden puls eller pace har null. */
data class Zone(val zone: ZoneName, val hr: HrRange?, val pace: PaceRange?)

/** En Garmin-pulszone og de zoner, den dækker. Z5 går op til max HR. */
data class GarminZone(val zone: GarminZoneName, val zones: List<ZoneName>, val hr: HrRange)

data class CalculatedZones(val zones: List<Zone>, val garminZones: List<GarminZone>)

/** Procentgrænserne af LT HR fra reglen. [from] = null: "under [to] %"; [to] = null: "over [from] %". */
data class LtHrPercent(val from: Int?, val to: Int?)

/** LT HR og LT pace kan ikke give zoner, der følger reglerne. [message] vises for atleten. */
class InvalidZonesException(message: String) : RuntimeException(message)

/**
 * Beregningerne bag CMD-04 "Calculate athlete zones" og default-værdierne i CMD-01. Ren beregning uden tilstand.
 */
object AthleteZones {

    /** Reglen "The HR zones are calculated as percentages of LT HR" (SVC-01, CMD-04). */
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
     * Zonerne, der følger hinanden uden huller eller overlap (reglen om hele slag, B7). Sub-threshold (94–97 %)
     * og Threshold (96–100 %) overlapper efter reglens egne procenter og scenariet "Threshold 162–169"; derfor
     * står Threshold uden for kæden og følges af Over LT2.
     */
    private val HR_CHAIN = listOf(
        ZoneName.RECOVERY to ZoneName.EASY_LONG,
        ZoneName.EASY_LONG to ZoneName.GREY_ZONE,
        ZoneName.GREY_ZONE to ZoneName.LT1_CEILING,
        ZoneName.LT1_CEILING to ZoneName.GREY_ZONE_STEADY,
        ZoneName.GREY_ZONE_STEADY to ZoneName.SUB_THRESHOLD,
        ZoneName.THRESHOLD to ZoneName.OVER_LT2,
    )

    /** LT pace, når atleten ikke kender sin LT (CMD-01): 6:00/km. */
    const val ESTIMATED_LT_PACE = 360

    /** Default max HR = 208 − 0.7 × alder (Tanaka), rundet til nærmeste hele slag (B9, resolved question 1). */
    fun defaultMaxHr(age: Int): Int = BigDecimal(208).subtract(BigDecimal("0.7").multiply(BigDecimal(age))).wholeBeats()

    /** Estimeret LT HR = 89 % af max HR, rundet til nærmeste hele slag (resolved question 1). */
    fun estimatedLtHr(maxHr: Int): Int = percentOf(maxHr, 89)

    /**
     * CMD-04 "Calculate athlete zones" (AGG-04):
     *
     * - Puls: hver grænse er procenten af LT HR rundet til nærmeste hele slag. "Under 77 %" slutter slaget før
     *   77 %, og "over 100 %" begynder slaget efter LT HR. Zonerne følger hinanden uden huller eller overlap:
     *   deler to nabozoner en grænse (86 % og 92 %), hører slaget til den laveste zone, og den næste begynder
     *   slaget efter; er der et hul mellem to zoner (88→89 % og 93→94 %), går den laveste zone op til slaget før
     *   den næste. Sub-threshold og Threshold overlapper efter reglens procenter.
     * - Pace: Recovery LT pace + 1:45 eller langsommere, Easy/long + 1:00 til + 1:30, Sub-threshold + 5–10″,
     *   Threshold ± 5″, korte threshold-stykker − 10–15″ og Over LT2 − 0:15 eller hurtigere (B8, resolved
     *   question 2). Grå zoner og LT1 ceiling har ingen pace.
     * - Garmin: Z1 Recovery, Z2 Easy/long, Z3 begge grå zoner og LT1 ceiling, Z4 Sub-threshold og Threshold,
     *   Z5 Over LT2 op til max HR.
     *
     * Kaster [InvalidZonesException], hvis værdierne ikke kan give zoner af hele slag over 0 uden huller og
     * overlap, en Z5 med mindst ét slag eller paces over 0.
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
