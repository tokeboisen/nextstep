package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal
import java.math.RoundingMode

// AGG-02 og AGG-03 "Athlete" er samme concept som Athlete i Feature-002 "Manage athlete running profile", så EVT-02,
// EVT-03 og EVT-04 gemmes i atletens stream, `athlete-profile:<username>`, og læses af AthleteRunningProfiles.

/**
 * EVT-02 "LT proposed" (AGG-02 Athlete: Proposed LT HR, Proposed LT Pace). [proposedLtPace] er hele sekunder pr. km og
 * [proposedLtHr] hele slag (reglen om afrunding); [proposedLtHr] er null, når løbet ikke giver LT HR (One mile, 5 km,
 * en distance i km eller uden average HR). [race] er løbet, forslaget kommer fra (VIEW-02).
 */
data class LtProposed(val proposedLtHr: Int?, val proposedLtPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtProposed"
    }
}

/**
 * EVT-03 "LT approved" (AGG-03 Athlete: LT HR, LT Pace): atletens LT efter godkendelsen. [ltHr] er den foreslåede LT HR
 * eller, når forslaget kun har LT pace, den nuværende LT HR, som bevares. EVT-03 er stimulussen EVT-07 i Feature-002,
 * som får Feature-002 SVC-01 "Athlete zones calculator" til at beregne zonerne (EVT-05).
 */
data class LtApproved(val ltHr: Int, val ltPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtApproved"
    }
}

/** EVT-04 "LT rejected" (CMD-04, implicit Aggregate): det afviste forslag. LT HR og LT pace bliver, som de er. */
data class LtRejected(val proposedLtHr: Int?, val proposedLtPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtRejected"
    }
}

/** Det, CMD-02 "Estimate LT" foreslår ud fra et løbsresultat. */
data class LtEstimate(val ltHr: Int?, val ltPace: Int)

/** Beregningen bag CMD-02 "Estimate LT" (reglerne i sektion 7). Ren beregning uden tilstand. */
object LtEstimation {

    /** Half marathon: average HR ≈ 96 % af LT HR. */
    private val HALF_MARATHON_SHARE = BigDecimal("0.96")

    /**
     * LT pace med Jack Daniels' VDOT ([Vdot.ltPace]) og LT HR efter distancen: 10 km giver LT HR = average HR, half
     * marathon LT HR = average HR / 0,96. One mile og 5 km løbes over LT og ændrer ikke LT HR, og uden average HR har
     * forslaget kun LT pace. LT pace rundes til hele sekunder pr. km og LT HR til hele slag. Null, hvis tiden er så lang,
     * at formlen ikke giver en LT pace.
     */
    fun estimate(race: RaceReference, finishingTime: Int, averageHr: Int?): LtEstimate? {
        require(finishingTime > 0) { "Finishing time skal være større end 0" }
        val ltPace = Vdot.ltPace(race.km().toDouble() * 1000, finishingTime / 60.0) ?: return null
        return LtEstimate(ltHr(race.distance, averageHr), ltPace)
    }

    /**
     * Om et løb på [distance] kan give en LT HR: kun 10 km og half marathon. En distance i km (det primære mål) giver
     * kun LT pace, også når den er 10 eller 21,0975 km, for reglen nævner kun 10 km og half marathon.
     */
    fun providesLtHr(distance: GoalDistance): Boolean = distance == GoalDistance.TEN_KM || distance == GoalDistance.HALF_MARATHON

    /** LT HR ud fra distancen og average HR: 10 km giver average HR, half marathon average HR / 0,96 i hele slag. */
    fun ltHr(distance: GoalDistance, averageHr: Int?): Int? = when {
        averageHr == null || !providesLtHr(distance) -> null
        distance == GoalDistance.HALF_MARATHON -> BigDecimal(averageHr).divide(HALF_MARATHON_SHARE, 0, RoundingMode.HALF_UP).intValueExact()
        else -> averageHr
    }
}
