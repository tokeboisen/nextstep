package dk.nextstep.runningcoach.athleteprofile.managegoals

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
 * Det, VIEW-01 "Goals" viser: det primære mål, de planlagte testløb og planens længde i uger.
 *
 * [planStart] er den gemte Plan start; før det første mål er sat ([planStartSaved] er false), er det den Plan start,
 * et mål sat i dag får. [planWeeks] er antallet af uger i planen fra Plan start til og med ugen med målet. [ltPace] er
 * den aktuelle LT pace (sekunder pr. km), som de forudsagte tider kommer fra; [predictedTimes] er den forudsagte tid i
 * sekunder for One mile, 5 km, 10 km og Half marathon, så VIEW-01 kan vise den, mens atleten vælger distance.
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
 * Det primære mål (AGG-01). [targetTime] er valgfri og vises kun ved siden af [predictedTime], den forudsagte tid
 * ud fra den aktuelle LT pace; "Run longer" har ingen forudsagt tid. Begge er i sekunder. [week] er planens uge.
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
 * Et testløb (AGG-02) i datoorden. [week] er planens uge. [daysToNext] er dagene til det næste testløb eller, for det
 * sidste testløb, til det primære mål; null, når der ikke er noget primært mål.
 */
data class TestRaceView(val distance: GoalDistance, val date: LocalDate, val week: Int, val daysToNext: Long?)

@Service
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
                GoalDistance.entries.filter { it.testRace }.associateWith { Vdot.predictedTime(pace, checkNotNull(it.km).toDouble()) }
            }.orEmpty(),
        )
    }

    /**
     * Den aktuelle LT pace fra Feature-002: den, de seneste zoner (EVT-05) er beregnet fra, ellers seneste EVT-02
     * "LT updated". Zonerne følger også en LT, der er godkendt efter et løb (Feature-007).
     */
    private fun currentLtPace(athlete: Athlete): Int? = profiles.load(athlete).let { it.zones?.ltPace ?: it.lt?.ltPace }

    /** Planens uge for [date]: uge 1 begynder på Plan start. */
    private fun week(planStart: LocalDate, date: LocalDate): Int = Math.floorDiv(ManageGoalsService.days(planStart, date), 7L).toInt() + 1
}
