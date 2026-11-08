package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managegoals.Goal
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfile
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculator
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.CalculatedZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.InvalidZonesException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * CMD-01 "Record race result" er afvist, fordi data ikke kan bruges. [message] er begrundelsen, som VIEW-01 "Race
 * result" viser atleten, og er derfor på engelsk.
 */
class InvalidRaceResultException(message: String) : RuntimeException(message)

/**
 * CMD-03 "Approve LT" eller CMD-04 "Reject LT" er afvist, f.eks. fordi der ikke er noget forslag. [message] er
 * begrundelsen, som VIEW-02 "LT proposal" viser atleten, og er derfor på engelsk.
 */
class InvalidLtProposalException(message: String) : RuntimeException(message)

/**
 * Body til CMD-01 "Record race result": løbet, atleten vælger ([distance] og [date], ISO-datoen YYYY-MM-DD),
 * [finishingTime] i sekunder og den valgfri [averageHr]. Felterne tages som tekst og decimaltal, så forkerte værdier
 * kan afvises med en begrundelse.
 */
data class RecordRaceResult(
    val distance: String? = null,
    val date: String? = null,
    val finishingTime: BigDecimal? = null,
    val averageHr: BigDecimal? = null,
)

/** Publiceres, når EVT-01 "Race result recorded" er gemt, så SVC-01 "LT estimator" kan reagere. */
data class RaceResultSaved(val athlete: Athlete, val event: RaceResultRecorded)

/** Et løb fra Feature-006 er enten et testløb eller det primære mål. */
enum class RaceKind { TEST_RACE, PRIMARY_GOAL }

/** Et testløb eller det primære mål fra atletens Goal (Feature-006). */
data class GoalRace(val kind: RaceKind, val race: RaceReference)

/**
 * LT efter en godkendelse af [proposal]: [ltHr] er den foreslåede LT HR eller den nuværende, [maxHr] den max HR,
 * zonerne beregnes med. [zones] er zonerne, SVC-01 i Feature-002 vil beregne; [problem] er begrundelsen, når de ikke
 * kan beregnes, og CMD-03 derfor afvises.
 */
data class LtAfterApproval(
    val proposal: LtProposed,
    val ltHr: Int?,
    val ltPace: Int,
    val maxHr: Int,
    val zones: CalculatedZones?,
    val problem: String?,
)

/** Kommandoerne, som atleten udfører fra VIEW-01 "Race result" og VIEW-02 "LT proposal". */
@Service
class ApproveLtAfterRaceService(
    private val raceResults: RaceResults,
    private val goals: Goals,
    private val profiles: AthleteRunningProfiles,
    private val zonesCalculator: AthleteZonesCalculator,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-01 "Record race result": AGG-01 Race → EVT-01 "Race result recorded" (US-01). SVC-01 "LT estimator" reagerer
     * på EVT-01 og foreslår en LT (CMD-02 → EVT-02), som VIEW-02 viser.
     *
     * Atleten vælger et testløb eller det primære mål, der er løbet (dato på eller før [today]), og som endnu ikke har
     * et resultat (VIEW-01). Finishing time er hele sekunder over 0, og average HR er valgfri og et helt tal over 0.
     */
    fun recordRaceResult(athlete: Athlete, command: RecordRaceResult, today: LocalDate = LocalDate.now(clock)) {
        val date = parseDate(command.date)
        val chosen = racesOf(goals.load(athlete)).firstOrNull { it.race.distance.name == command.distance && it.race.date == date }
            ?: throw InvalidRaceResultException("Choose a test race or the primary goal that has been run.")
        if (chosen.race.date > today) throw InvalidRaceResultException("${name(chosen).replaceFirstChar(Char::uppercase)} has not been run yet.")
        val finishingTime = command.finishingTime?.let(::wholeNumberAboveZero)
            ?: throw InvalidRaceResultException("Finishing time must be a whole number of seconds greater than 0.")
        val averageHr = command.averageHr?.let {
            wholeNumberAboveZero(it) ?: throw InvalidRaceResultException("Average HR must be a whole number greater than 0.")
        }
        val races = raceResults.load(athlete)
        if (races.result(chosen.race) != null) throw InvalidRaceResultException("A result has already been recorded for ${name(chosen)}.")
        LtEstimation.estimate(chosen.race, finishingTime, averageHr)
            ?: throw InvalidRaceResultException("The finishing time is too slow to calculate an LT pace.")
        val event = RaceResultRecorded(chosen.race.distance, chosen.race.distanceInKm, chosen.race.date, finishingTime, averageHr)
        raceResults.append(athlete, races.version, RaceResultRecorded.TYPE, event)
        publisher.publishEvent(RaceResultSaved(athlete, event))
    }

    /**
     * CMD-03 "Approve LT": AGG-03 Athlete → EVT-03 "LT approved" (US-02). EVT-03 er stimulussen EVT-07 i Feature-002,
     * så Feature-002 SVC-01 "Athlete zones calculator" beregner zonerne (CMD-04 → EVT-05).
     *
     * LT sættes kun, når atleten godkender et forslag. Har forslaget kun LT pace, bevares den nuværende LT HR. Kan
     * zonerne ikke beregnes ud fra den nye LT, afvises CMD-03, før noget gemmes, så EVT-03 altid følges af EVT-05.
     */
    fun approveLt(athlete: Athlete) {
        val profile = profiles.load(athlete)
        val proposal = profile.ltProposal ?: throw InvalidLtProposalException("There is no LT proposal to approve.")
        val after = afterApproval(athlete, profile, proposal)
        after.problem?.let { throw InvalidLtProposalException(it) }
        val event = LtApproved(checkNotNull(after.ltHr), after.ltPace, proposal.race)
        profiles.append(athlete, profile.version, LtApproved.TYPE, event)
        // EVT-03 "LT approved" → Feature-002 EVT-07 → Feature-002 SVC-01 → CMD-04 → EVT-05.
        zonesCalculator.onLtApproved(athlete, event.ltHr, event.ltPace)
    }

    /** CMD-04 "Reject LT" → EVT-04 "LT rejected" (US-03): LT HR og LT pace bliver, som de er. */
    fun rejectLt(athlete: Athlete) {
        val profile = profiles.load(athlete)
        val proposal = profile.ltProposal ?: throw InvalidLtProposalException("There is no LT proposal to reject.")
        profiles.append(athlete, profile.version, LtRejected.TYPE, LtRejected(proposal.proposedLtHr, proposal.proposedLtPace, proposal.race))
    }

    /**
     * Atletens LT og zoner, hvis [proposal] godkendes (VIEW-02 viser, hvordan zonerne ændres). Max HR er Feature-002's
     * Max HR eller default max HR ud fra atletens alder i dag, som når SVC-01 i Feature-002 beregner zonerne.
     */
    fun afterApproval(athlete: Athlete, profile: AthleteRunningProfile, proposal: LtProposed): LtAfterApproval {
        val ltHr = proposal.proposedLtHr ?: profile.lt?.ltHr
        val maxHr = profile.lt?.maxHr ?: AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock)))
        if (ltHr == null) {
            return LtAfterApproval(
                proposal, null, proposal.proposedLtPace, maxHr, null,
                "The proposal has LT pace only, and your running profile has no LT HR to keep. Set your LT HR in your running profile first.",
            )
        }
        return try {
            LtAfterApproval(proposal, ltHr, proposal.proposedLtPace, maxHr, AthleteZones.calculate(ltHr, proposal.proposedLtPace, maxHr), null)
        } catch (e: InvalidZonesException) {
            LtAfterApproval(proposal, ltHr, proposal.proposedLtPace, maxHr, null, "The zones cannot be calculated from the proposed LT. ${e.message}")
        }
    }

    companion object {
        /**
         * Testløbene og det primære mål i [goal] i datoorden. "Run longer" har ingen løbsdistance og er ikke et løb
         * (Feature-006).
         */
        fun racesOf(goal: Goal): List<GoalRace> {
            val testRaces = goal.testRaces.map { GoalRace(RaceKind.TEST_RACE, RaceReference(it.distance, null, it.date)) }
            val primaryGoal = goal.primaryGoal?.takeIf { it.km() != null }
                ?.let { GoalRace(RaceKind.PRIMARY_GOAL, RaceReference(it.distance, it.distanceInKm, it.date)) }
            return (testRaces + listOfNotNull(primaryGoal)).sortedBy { it.race.date }
        }

        /** "the test race 5 km on Saturday 23 January 2027" eller "the primary goal 7.5 km on …". */
        fun name(race: GoalRace): String =
            (if (race.kind == RaceKind.TEST_RACE) "the test race " else "the primary goal ") +
                "${ManageGoalsService.name(race.race.distance, race.race.distanceInKm)} on ${ManageGoalsService.date(race.race.date)}"

        private fun parseDate(value: String?): LocalDate? =
            value?.let { try { LocalDate.parse(it.trim()) } catch (e: DateTimeParseException) { null } }

        private fun wholeNumberAboveZero(value: BigDecimal): Int? =
            value.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }?.let { runCatching { it.intValueExact() }.getOrNull() }
    }
}
