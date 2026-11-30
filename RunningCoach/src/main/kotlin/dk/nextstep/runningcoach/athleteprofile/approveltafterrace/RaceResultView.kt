package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * What VIEW-01 "Race result" shows: the test races and the primary goal that have been run (date on or before [today]),
 * in date order, each with its result when it has been recorded (EVT-01). The athlete picks a race without a result and
 * enters finishing time and average HR (CMD-01). [ltProposalPending] is true when an LT proposal (EVT-02) is waiting for
 * the athlete in VIEW-02 "LT proposal".
 */
data class RaceResultsView(val today: LocalDate, val races: List<RaceView>, val ltProposalPending: Boolean)

/**
 * A test race or the primary goal (AGG-01 Race). [recorded] is true when the result has been recorded; then
 * [finishingTime] (seconds) and possibly [averageHr] are filled in. [providesLtHr] is true for 10 km and half marathon,
 * the only distances that give an LT HR (CMD-02).
 */
data class RaceView(
    val kind: RaceKind,
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val providesLtHr: Boolean,
    val recorded: Boolean,
    val finishingTime: Int?,
    val averageHr: Int?,
)

@Service
@Profile(Apps.ATHLETE)
class RaceResultViews(
    private val goals: Goals,
    private val raceResults: RaceResults,
    private val profiles: AthleteRunningProfiles,
) {

    fun view(athlete: Athlete, today: LocalDate): RaceResultsView {
        val results = raceResults.load(athlete)
        val races = ApproveLtAfterRaceService.racesOf(goals.load(athlete)).filter { it.race.date <= today }.map { (kind, race) ->
            val result = results.result(race)
            RaceView(
                kind = kind,
                distance = race.distance,
                distanceInKm = race.distanceInKm,
                date = race.date,
                providesLtHr = LtEstimation.providesLtHr(race.distance),
                recorded = result != null,
                finishingTime = result?.finishingTime,
                averageHr = result?.averageHr,
            )
        }
        return RaceResultsView(today, races, profiles.load(athlete).ltProposal != null)
    }
}
