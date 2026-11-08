package dk.nextstep.runningcoach.athleteprofile

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Jack Daniels' VDOT formula from Feature-007 "Approve LT after race" (CMD-02). With v = distance / time in m/min and
 * t = time in minutes: VO2 = −4.60 + 0.182258·v + 0.000104·v², %VO2max = 0.8 + 0.1894393·e^(−0.012778·t) +
 * 0.2989558·e^(−0.1932605·t) and VDOT = VO2 / %VO2max. LT pace is the pace whose VO2 is 88 % of VDOT.
 *
 * The formula is shared by the bounded context Athlete Profile: Feature-007 proposes LT pace from a race result
 * ([ltPace]), and Feature-006 "Manage goals" shows the predicted time from the current LT pace ([predictedTime], B12).
 */
object Vdot {

    /** LT pace is the pace whose VO2 is 88 % of VDOT. */
    private const val LT_SHARE = 0.88

    // The coefficients in VO2 = C + B·v + A·v².
    private const val C = -4.60
    private const val B = 0.182258
    private const val A = 0.000104

    /** VO2 at [velocity] metres per minute. */
    fun vo2(velocity: Double): Double = C + B * velocity + A * velocity * velocity

    /** The share of VO2max that can be held for [minutes] minutes. */
    fun percentVo2Max(minutes: Double): Double =
        0.8 + 0.1894393 * exp(-0.012778 * minutes) + 0.2989558 * exp(-0.1932605 * minutes)

    /** VDOT for [meters] run in [minutes] minutes. */
    fun vdot(meters: Double, minutes: Double): Double = vo2(meters / minutes) / percentVo2Max(minutes)

    /** The VDOT that gives [ltPace] (seconds per km) as LT pace. */
    fun fromLtPace(ltPace: Int): Double = vo2(60_000.0 / ltPace) / LT_SHARE

    /**
     * The speed in metres per minute whose VO2 is 88 % of VDOT for [meters] run in [minutes] minutes: the VO2 equation
     * solved for v. If the time is so long that the equation has no speed above 0, the answer is 0 or less.
     */
    fun ltVelocity(meters: Double, minutes: Double): Double {
        val vo2 = LT_SHARE * vdot(meters, minutes)
        return (-B + sqrt(B * B - 4 * A * (C - vo2))) / (2 * A)
    }

    /**
     * Feature-007 CMD-02 "Estimate LT": LT pace in whole seconds per km for [meters] run in [minutes] minutes
     * (the rule about rounding to whole seconds, AGG-02). Null if the time is so long that the formula gives no pace.
     */
    fun ltPace(meters: Double, minutes: Double): Int? {
        require(meters > 0 && minutes > 0) { "Distance and time must be greater than 0" }
        val velocity = ltVelocity(meters, minutes)
        if (!(velocity > 0)) return null
        return (60_000.0 / velocity).takeIf { it.isFinite() && it < Int.MAX_VALUE }?.roundToInt()
    }

    /**
     * The predicted time in whole seconds for [km] from [ltPace] (seconds per km): the time that, with the VDOT formula,
     * gives exactly that LT pace (Feature-006, B12). VDOT falls with time for a given distance, so the time is found by
     * bisection between 50 and 600 m/min.
     */
    fun predictedTime(ltPace: Int, km: Double): Int {
        require(ltPace > 0 && km > 0) { "LT pace and distance must be greater than 0" }
        val meters = km * 1000
        val target = fromLtPace(ltPace)
        var fast = meters / MAX_VELOCITY
        var slow = meters / MIN_VELOCITY
        repeat(ITERATIONS) {
            val minutes = (fast + slow) / 2
            if (vdot(meters, minutes) > target) fast = minutes else slow = minutes
        }
        return ((fast + slow) / 2 * 60).roundToInt()
    }

    private const val MIN_VELOCITY = 50.0
    private const val MAX_VELOCITY = 600.0
    private const val ITERATIONS = 100
}
