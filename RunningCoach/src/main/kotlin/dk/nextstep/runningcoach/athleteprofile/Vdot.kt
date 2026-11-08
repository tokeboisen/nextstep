package dk.nextstep.runningcoach.athleteprofile

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Jack Daniels' VDOT-formel fra Feature-007 "Approve LT after race" (CMD-02). Med v = distance / tid i m/min og
 * t = tid i minutter: VO2 = −4,60 + 0,182258·v + 0,000104·v², %VO2max = 0,8 + 0,1894393·e^(−0,012778·t) +
 * 0,2989558·e^(−0,1932605·t) og VDOT = VO2 / %VO2max. LT pace er den pace, hvis VO2 er 88 % af VDOT.
 *
 * Formlen er fælles for bounded context Athlete Profile: Feature-007 foreslår LT pace ud fra et løbsresultat
 * ([ltPace]), og Feature-006 "Manage goals" viser den forudsagte tid ud fra den aktuelle LT pace ([predictedTime], B12).
 */
object Vdot {

    /** LT pace er den pace, hvis VO2 er 88 % af VDOT. */
    private const val LT_SHARE = 0.88

    // Koefficienterne i VO2 = C + B·v + A·v².
    private const val C = -4.60
    private const val B = 0.182258
    private const val A = 0.000104

    /** VO2 ved [velocity] meter pr. minut. */
    fun vo2(velocity: Double): Double = C + B * velocity + A * velocity * velocity

    /** Den andel af VO2max, der kan holdes i [minutes] minutter. */
    fun percentVo2Max(minutes: Double): Double =
        0.8 + 0.1894393 * exp(-0.012778 * minutes) + 0.2989558 * exp(-0.1932605 * minutes)

    /** VDOT for [meters] løbet på [minutes] minutter. */
    fun vdot(meters: Double, minutes: Double): Double = vo2(meters / minutes) / percentVo2Max(minutes)

    /** VDOT, der giver [ltPace] (sekunder pr. km) som LT pace. */
    fun fromLtPace(ltPace: Int): Double = vo2(60_000.0 / ltPace) / LT_SHARE

    /**
     * Den hastighed i meter pr. minut, hvis VO2 er 88 % af VDOT for [meters] løbet på [minutes] minutter: VO2-ligningen
     * løst for v. Er tiden så lang, at ligningen ikke har en hastighed over 0, er svaret 0 eller mindre.
     */
    fun ltVelocity(meters: Double, minutes: Double): Double {
        val vo2 = LT_SHARE * vdot(meters, minutes)
        return (-B + sqrt(B * B - 4 * A * (C - vo2))) / (2 * A)
    }

    /**
     * Feature-007 CMD-02 "Estimate LT": LT pace i hele sekunder pr. km for [meters] løbet på [minutes] minutter
     * (reglen om afrunding til hele sekunder, AGG-02). Null, hvis tiden er så lang, at formlen ikke giver en pace.
     */
    fun ltPace(meters: Double, minutes: Double): Int? {
        require(meters > 0 && minutes > 0) { "Distance og tid skal være større end 0" }
        val velocity = ltVelocity(meters, minutes)
        if (!(velocity > 0)) return null
        return (60_000.0 / velocity).takeIf { it.isFinite() && it < Int.MAX_VALUE }?.roundToInt()
    }

    /**
     * Den forudsagte tid i hele sekunder for [km] ud fra [ltPace] (sekunder pr. km): den tid, der med VDOT-formlen
     * giver netop den LT pace (Feature-006, B12). VDOT falder med tiden for en given distance, så tiden findes ved
     * halvering mellem 50 og 600 m/min.
     */
    fun predictedTime(ltPace: Int, km: Double): Int {
        require(ltPace > 0 && km > 0) { "LT pace og distance skal være større end 0" }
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
