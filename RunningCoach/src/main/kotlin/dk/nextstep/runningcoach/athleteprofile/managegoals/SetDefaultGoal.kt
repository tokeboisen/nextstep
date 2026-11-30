package dk.nextstep.runningcoach.athleteprofile.managegoals

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.LocalDate
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "Set default goal": reacts to EVT-04 "Primary goal removed" and performs CMD-04 "Set primary goal" →
 * EVT-05 "Primary goal set" with the default goal "Run longer".
 */
@Service
@Profile(Apps.ATHLETE)
class SetDefaultGoal(private val goals: Goals) {

    /** EVT-04 "Primary goal removed" → SVC-01 → CMD-04. */
    @EventListener
    fun on(recorded: PrimaryGoalRemovedRecorded) {
        setPrimaryGoal(recorded.athlete, recorded.event.date)
    }

    /**
     * CMD-04 "Set primary goal" → EVT-05 "Primary goal set": "Run longer" is a generic goal without a race distance and
     * without a target time. It keeps the date from the removed goal, so the time frame is the same, and Plan start and
     * the test races stay as they are.
     *
     * If someone else writes to the stream at the same time, Goal is read again. If the athlete has meanwhile set a new
     * primary goal (CMD-01), there is nothing to replace, and CMD-04 stores nothing.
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
