package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * Det, VIEW-01 "Race result" viser: testløbene og det primære mål, der er løbet (dato på eller før [today]), i
 * datoorden, hvert med sit resultat, når det er registreret (EVT-01). Atleten vælger et løb uden resultat og taster
 * finishing time og average HR (CMD-01). [ltProposalPending] er true, når et LT-forslag (EVT-02) venter på atleten i
 * VIEW-02 "LT proposal".
 */
data class RaceResultsView(val today: LocalDate, val races: List<RaceView>, val ltProposalPending: Boolean)

/**
 * Et testløb eller det primære mål (AGG-01 Race). [recorded] er true, når resultatet er registreret; så er
 * [finishingTime] (sekunder) og evt. [averageHr] udfyldt. [providesLtHr] er true for 10 km og half marathon, de eneste
 * distancer, der giver en LT HR (CMD-02).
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
