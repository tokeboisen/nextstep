package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.Goal
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfile
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.usermanagement.Athlete
import org.springframework.stereotype.Component

// Bounded context Coaching, use case "Calculate training plan": ProducktOwner/contexts/coaching/features/Feature-003-calculate-training-plan.md

/**
 * What the athlete is missing before the Training plan engine (SVC-01) can build a training plan: primary goal, zones,
 * available days and weekly distance. The Athlete app shows it while there is no plan; Coach checks it before building.
 */
@Component
class PlanPrerequisites(
    private val goals: Goals,
    private val profiles: AthleteRunningProfiles,
) {

    fun missing(athlete: Athlete): List<String> = missing(goals.load(athlete), profiles.load(athlete))

    companion object {
        fun missing(goal: Goal, profile: AthleteRunningProfile): List<String> = buildList {
            if (goal.primaryGoal == null) add("primary goal")
            if (profile.zones == null) add("LT HR and LT pace")
            if (profile.availableDays.isNullOrEmpty()) add("available days")
            if (profile.weeklyDistance == null) add("weekly distance")
        }
    }
}
