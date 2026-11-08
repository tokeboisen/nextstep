package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "LT estimator": reagerer på EVT-01 "Race result recorded" og udfører CMD-02 "Estimate LT" → EVT-02 "LT
 * proposed". Hvert registreret resultat giver et LT-forslag, også fra det primære mål; LT ændres først, når atleten
 * godkender det (CMD-03).
 */
@Service
class LtEstimator(private val profiles: AthleteRunningProfiles) {

    /** EVT-01 "Race result recorded" → SVC-01 → CMD-02. */
    @EventListener
    fun on(saved: RaceResultSaved) {
        estimateLt(saved.athlete, saved.event)
    }

    /**
     * CMD-02 "Estimate LT": AGG-02 Athlete → EVT-02 "LT proposed" med LT pace fra VDOT-formlen og LT HR fra 10 km eller
     * half marathon (reglerne i sektion 7, [LtEstimation]). EVT-02 gemmes i atletens stream, `athlete-profile:<username>`.
     * Skriver en anden til streamen samtidig, læses den igen, så forslaget ikke går tabt efter et gemt EVT-01.
     */
    fun estimateLt(athlete: Athlete, result: RaceResultRecorded) {
        val estimate = checkNotNull(LtEstimation.estimate(result.race(), result.finishingTime, result.averageHr)) {
            "CMD-01 gemmer kun resultater, der giver en LT pace"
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
