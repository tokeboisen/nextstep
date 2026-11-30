package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "LT estimator": reacts to EVT-01 "Race result recorded" and performs CMD-02 "Estimate LT" → EVT-02 "LT
 * proposed". Every recorded result gives an LT proposal, also from the primary goal; LT only changes when the athlete
 * approves it (CMD-03).
 */
@Service
@Profile(Apps.ATHLETE)
class LtEstimator(private val profiles: AthleteRunningProfiles) {

    /** EVT-01 "Race result recorded" → SVC-01 → CMD-02. */
    @EventListener
    fun on(saved: RaceResultSaved) {
        estimateLt(saved.athlete, saved.event)
    }

    /**
     * CMD-02 "Estimate LT": AGG-02 Athlete → EVT-02 "LT proposed" with LT pace from the VDOT formula and LT HR from 10 km or
     * half marathon (the rules in section 7, [LtEstimation]). EVT-02 is stored in the athlete's stream, `athlete-profile:<username>`.
     * If someone else writes to the stream at the same time, it is read again, so the proposal is not lost after a stored EVT-01.
     */
    fun estimateLt(athlete: Athlete, result: RaceResultRecorded) {
        val estimate = checkNotNull(LtEstimation.estimate(result.race(), result.finishingTime, result.averageHr)) {
            "CMD-01 only stores results that give an LT pace"
        }
        val event = LtProposed(estimate.ltHr, estimate.ltPace, result.race())
        repeat(ATTEMPTS) { attempt ->
            try {
                profiles.append(athlete, profiles.load(athlete).version, LtProposed.TYPE, event)
                return
            } catch (e: WrongExpectedVersionException) {
                if (attempt == ATTEMPTS - 1) throw e
            }
        }
    }

    private companion object {
        const val ATTEMPTS = 3
    }
}
