package dk.nextstep.runningcoach.athleteprofile.managegoals

import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.LocalDate
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "Set default goal": reagerer på EVT-04 "Primary goal removed" og udfører CMD-04 "Set primary goal" →
 * EVT-05 "Primary goal set" med standardmålet "Run longer".
 */
@Service
class SetDefaultGoal(private val goals: Goals) {

    /** EVT-04 "Primary goal removed" → SVC-01 → CMD-04. */
    @EventListener
    fun on(recorded: PrimaryGoalRemovedRecorded) {
        setPrimaryGoal(recorded.athlete, recorded.event.date)
    }

    /**
     * CMD-04 "Set primary goal" → EVT-05 "Primary goal set": "Run longer" er et generisk mål uden løbsdistance og
     * uden target time. Det beholder datoen fra det fjernede mål, så tidsrammen er den samme, og Plan start og
     * testløbene bliver, som de er.
     *
     * Skriver en anden til streamen samtidig, læses Goal igen. Har atleten i mellemtiden selv sat et nyt primært mål
     * (CMD-01), er der intet at erstatte, og CMD-04 gemmer intet.
     */
    fun setPrimaryGoal(athlete: Athlete, date: LocalDate) {
        repeat(ATTEMPTS) { attempt ->
            val goal = goals.load(athlete)
            if (goal.primaryGoal != null) return
            val event = PrimaryGoalSet(GoalDistance.RUN_LONGER, null, date, checkNotNull(goal.planStart), null)
            try {
                goals.append(athlete, goal.version, PrimaryGoalSet.TYPE, event)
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
