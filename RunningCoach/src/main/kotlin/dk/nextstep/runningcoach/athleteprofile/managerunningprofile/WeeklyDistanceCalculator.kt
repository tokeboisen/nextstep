package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletions
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivityRecorded
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletionUndoneRecorded
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletion
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

// Bounded context Athlete Profile, use case "Manage athlete running profile":
// ProducktOwner/contexts/athlete-profile/features/Feature-002-manage-athlete-running-profile.md

/** Run km of each complete week, for the weekly distance (SVC-02) and the plan's adaptation (Plan-rules.md, R-27). */
object WeeklyDistance {

    /** The latest weeks used for the weekly distance, and the least number of them before it is calculated. */
    const val WEEKS = 4
    const val MIN_WEEKS = 2

    /**
     * Run km per complete week (Monday to Sunday, before the week with [today]) that has at least one completed workout,
     * oldest first. Recovery runs do not count (R-26). A completed workout counts with the distance of its Completed
     * activity, otherwise with its planned distance. Only weeks that start after [after] are included.
     */
    fun completeWeeks(plan: TrainingPlan, completions: Map<String, WorkoutCompletion>, today: LocalDate, after: LocalDate? = null): List<Pair<Int, BigDecimal>> {
        val currentMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return plan.weeks.filter { week ->
            val monday = plan.dateOf(week.number, 0)
            monday < currentMonday && (after == null || monday > after)
        }.mapNotNull { week ->
            val done = plan.workouts.filter { it.week == week.number && it.type != WorkoutType.RECOVERY && completions[it.id]?.completed == true }
            if (done.isEmpty()) {
                null
            } else {
                week.number to done.fold(BigDecimal.ZERO) { sum, w ->
                    val c = completions[w.id]
                    sum + (c?.garminActivity?.distance ?: c?.completedActivity?.distance ?: w.distance ?: BigDecimal.ZERO)
                }
            }
        }
    }

    /** The average of the latest [WEEKS] complete weeks in whole km; null with fewer than [MIN_WEEKS] weeks. */
    fun calculate(weeks: List<Pair<Int, BigDecimal>>): BigDecimal? {
        val latest = weeks.takeLast(WEEKS)
        if (latest.size < MIN_WEEKS) return null
        return latest.fold(BigDecimal.ZERO) { sum, (_, km) -> sum + km }.divide(BigDecimal(latest.size), 0, RoundingMode.HALF_UP)
    }
}

/**
 * SVC-02 "Weekly distance calculator": reacts to the stimuli EVT-08/EVT-09 (Feature-004 EVT-04/EVT-05) and EVT-10
 * (Feature-004 EVT-03) and performs CMD-05 "Calculate weekly distance" → AGG-05 Athlete → EVT-06 "Weekly distance
 * calculated", only when the value changes. A weekly distance the athlete has entered applies until there are
 * [WeeklyDistance.MIN_WEEKS] complete weeks after it.
 */
@Service
@Profile(Apps.ATHLETE)
class WeeklyDistanceCalculator(
    private val trainingPlans: TrainingPlans,
    private val workoutCompletions: WorkoutCompletions,
    private val profiles: AthleteRunningProfiles,
    private val athletes: Athletes,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {

    @EventListener
    fun onCompletedActivity(event: CompletedActivityRecorded) = react(event.trainingPlan)

    @EventListener
    fun onCompletionUndone(event: CompletionUndoneRecorded) = react(event.trainingPlan)

    private fun react(trainingPlan: String) {
        val owner = trainingPlans.latest(trainingPlan)?.athlete?.let(athletes::find) ?: return
        // Without consent to health data SVC-02 does not react (Feature-016).
        if (!consents.consented(owner)) return
        calculateWeeklyDistance(owner)
    }

    /** CMD-05 "Calculate weekly distance" for [athlete] on [today]; returns the recorded EVT-06, or null. */
    fun calculateWeeklyDistance(athlete: Athlete, today: LocalDate = LocalDate.now(clock)): WeeklyDistanceCalculated? {
        val plan = trainingPlans.ofAthlete(athlete)?.trainingPlan ?: return null
        val profile = profiles.load(athlete)
        val enteredOn = profile.weeklyDistanceEnteredAt?.atZone(ZoneId.systemDefault())?.toLocalDate()
        val completions = workoutCompletions.completions(plan.workouts.map { it.id })
        val weeks = WeeklyDistance.completeWeeks(plan, completions, today, after = enteredOn)
        val km = WeeklyDistance.calculate(weeks) ?: return null
        if (profile.weeklyDistance?.compareTo(km) == 0) return null
        val event = WeeklyDistanceCalculated(km, minOf(weeks.size, WeeklyDistance.WEEKS))
        profiles.append(athlete, profile.version, WeeklyDistanceCalculated.TYPE, event)
        return event
    }
}
