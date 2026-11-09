package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal
import java.math.RoundingMode

// AGG-02 and AGG-03 "Athlete" are the same concept as Athlete in Feature-002 "Manage athlete running profile", so EVT-02,
// EVT-03 and EVT-04 are stored in the athlete's stream, `athlete-profile:<username>`, and read by AthleteRunningProfiles.

/**
 * EVT-02 "LT proposed" (AGG-02 Athlete: Proposed LT HR, Proposed LT Pace). [proposedLtPace] is whole seconds per km and
 * [proposedLtHr] whole beats (the rounding rule); [proposedLtHr] is null when the race gives no LT HR (One mile, 5 km,
 * a distance in km or without average HR). [race] is the race the proposal comes from (VIEW-02).
 */
data class LtProposed(val proposedLtHr: Int?, val proposedLtPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtProposed"
    }
}

/**
 * EVT-03 "LT approved" (AGG-03 Athlete: LT HR, LT Pace): the athlete's LT after approval. [ltHr] is the proposed LT HR
 * or, when the proposal only has LT pace, the current LT HR, which is kept. EVT-03 is the stimulus EVT-07 in Feature-002,
 * which makes Feature-002 SVC-01 "Athlete zones calculator" calculate the zones (EVT-05).
 */
data class LtApproved(val ltHr: Int, val ltPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtApproved"
    }
}

/** EVT-04 "LT rejected" (CMD-04, implicit Aggregate): the rejected proposal. LT HR and LT pace stay as they are. */
data class LtRejected(val proposedLtHr: Int?, val proposedLtPace: Int, val race: RaceReference) {
    companion object {
        const val TYPE = "LtRejected"
    }
}

/** What CMD-02 "Estimate LT" proposes from a race result. */
data class LtEstimate(val ltHr: Int?, val ltPace: Int)

/** The calculation behind CMD-02 "Estimate LT" (the rules in section 7). Pure calculation without state. */
object LtEstimation {

    /** Half marathon: average HR ≈ 96 % of LT HR. */
    private val HALF_MARATHON_SHARE = BigDecimal("0.96")

    /**
     * LT pace with Jack Daniels' VDOT ([Vdot.ltPace]) and LT HR by distance: 10 km gives LT HR = average HR, half
     * marathon LT HR = average HR / 0.96. One mile and 5 km are run above LT and do not change LT HR, and without average HR
     * the proposal only has LT pace. LT pace is rounded to whole seconds per km and LT HR to whole beats. Null if the time is
     * so long that the formula gives no LT pace.
     */
    fun estimate(race: RaceReference, finishingTime: Int, averageHr: Int?): LtEstimate? {
        require(finishingTime > 0) { "Finishing time must be greater than 0" }
        // Feature-007: a race longer than a marathon (the Ultra group) gives no LT proposal; VDOT is not valid there.
        if (race.km() > MARATHON_KM) return null
        val ltPace = Vdot.ltPace(race.km().toDouble() * 1000, finishingTime / 60.0) ?: return null
        return LtEstimate(ltHr(race.distance, averageHr), ltPace)
    }

    /**
     * Whether a race over [distance] can give an LT HR: only 10 km and half marathon. A distance in km (the primary goal)
     * only gives LT pace, even when it is 10 or 21.0975 km, because the rule only mentions 10 km and half marathon.
     */
    fun providesLtHr(distance: GoalDistance): Boolean = distance == GoalDistance.TEN_KM || distance == GoalDistance.HALF_MARATHON

    /** LT HR from the distance and average HR: 10 km gives average HR, half marathon average HR / 0.96 in whole beats. */
    fun ltHr(distance: GoalDistance, averageHr: Int?): Int? = when {
        averageHr == null || !providesLtHr(distance) -> null
        distance == GoalDistance.HALF_MARATHON -> BigDecimal(averageHr).divide(HALF_MARATHON_SHARE, 0, RoundingMode.HALF_UP).intValueExact()
        else -> averageHr
    }
}

/** The marathon's length; longer races give no LT proposal (Feature-007, Training-Race.md). */
private val MARATHON_KM = java.math.BigDecimal("42.195")
