package dk.nextstep.runningcoach.athleteprofile.managegoals

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import org.springframework.stereotype.Service

/**
 * What VIEW-01 "Goals" shows: the primary goal, the planned test races and the length of the plan in weeks.
 *
 * [planStart] is the stored Plan start; before the first goal is set ([planStartSaved] is false), it is the Plan start
 * a goal set today would get. [planWeeks] is the number of weeks in the plan from Plan start up to and including the week
 * with the goal. [ltPace] is the current LT pace (seconds per km) the predicted times come from; [predictedTimes] is the
 * predicted time in seconds for One mile, 5 km, 10 km and Half marathon, so VIEW-01 can show it while the athlete picks
 * a distance.
 */
data class GoalsView(
    val primaryGoal: PrimaryGoalView?,
    val planStart: LocalDate,
    val planStartSaved: Boolean,
    val planWeeks: Int?,
    val testRaces: List<TestRaceView>,
    val ltPace: Int?,
    val predictedTimes: Map<GoalDistance, Int>,
)

/**
 * The primary goal (AGG-01). [targetTime] is optional and is only shown next to [predictedTime], the predicted time
 * from the current LT pace; "Run longer" has no predicted time. Both are in seconds. [week] is the plan's week.
 */
data class PrimaryGoalView(
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val week: Int,
    val targetTime: Int?,
    val predictedTime: Int?,
)

/**
 * A test race (AGG-02) in date order. [week] is the plan's week. [daysToNext] is the days to the next test race or, for
 * the last test race, to the primary goal; null when there is no primary goal.
 */
data class TestRaceView(val distance: GoalDistance, val date: LocalDate, val week: Int, val daysToNext: Long?)

@Service
@Profile(Apps.ATHLETE)
class GoalsViews(
    private val goals: Goals,
    private val profiles: AthleteRunningProfiles,
    private val clock: Clock,
) {

    fun view(athlete: Athlete): GoalsView {
        val goal = goals.load(athlete)
        val planStart = goal.planStart ?: LocalDate.now(clock).with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val ltPace = currentLtPace(athlete)
        val primaryGoal = goal.primaryGoal
        val testRaces = goal.testRaces.sortedBy { it.date }
        return GoalsView(
            primaryGoal = primaryGoal?.let {
                PrimaryGoalView(
                    distance = it.distance,
                    distanceInKm = it.distanceInKm,
                    date = it.date,
                    week = week(planStart, it.date),
                    targetTime = it.targetTime,
                    predictedTime = it.km()?.let { km -> ltPace?.let { pace -> Vdot.predictedTime(pace, km.toDouble()) } },
                )
            },
            planStart = planStart,
            planStartSaved = goal.planStart != null,
            planWeeks = primaryGoal?.let { week(planStart, it.date) },
            testRaces = testRaces.mapIndexed { i, race ->
                val next = testRaces.getOrNull(i + 1)?.date ?: primaryGoal?.date
                TestRaceView(race.distance, race.date, week(planStart, race.date), next?.let { ManageGoalsService.days(race.date, it) })
            },
            ltPace = ltPace,
            predictedTimes = ltPace?.let { pace ->
                GoalDistance.entries.filter { it.km != null }.associateWith { Vdot.predictedTime(pace, checkNotNull(it.km).toDouble()) }
            }.orEmpty(),
        )
    }

    /**
     * The current LT pace from Feature-002: the one the latest zones (EVT-05) were calculated from, otherwise the latest
     * EVT-02 "LT updated". The zones also follow an LT that has been approved after a race (Feature-007).
     */
    private fun currentLtPace(athlete: Athlete): Int? = profiles.load(athlete).let { it.zones?.ltPace ?: it.lt?.ltPace }

    /** The plan's week for [date]: week 1 begins on Plan start. */
    private fun week(planStart: LocalDate, date: LocalDate): Int = Math.floorDiv(ManageGoalsService.days(planStart, date), 7L).toInt() + 1
}
