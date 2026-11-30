package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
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
 * CMD-01 "Record race result" is rejected because the data cannot be used. [message] is the reason that VIEW-01 "Race
 * result" shows the athlete, and is therefore in English.
 */
class InvalidRaceResultException(message: String) : RuntimeException(message)

/**
 * CMD-03 "Approve LT" or CMD-04 "Reject LT" is rejected, e.g. because there is no proposal. [message] is the reason
 * that VIEW-02 "LT proposal" shows the athlete, and is therefore in English.
 */
class InvalidLtProposalException(message: String) : RuntimeException(message)

/**
 * Body for CMD-01 "Record race result": the race the athlete picks ([distance] and [date], the ISO date YYYY-MM-DD),
 * [finishingTime] in seconds and the optional [averageHr]. The fields are taken as text and decimals, so invalid values
 * can be rejected with a reason.
 */
data class RecordRaceResult(
    val distance: String? = null,
    val date: String? = null,
    val finishingTime: BigDecimal? = null,
    val averageHr: BigDecimal? = null,
)

/** Published when EVT-01 "Race result recorded" has been stored, so SVC-01 "LT estimator" can react. */
data class RaceResultSaved(val athlete: Athlete, val event: RaceResultRecorded)

/** A race from Feature-006 is either a test race or the primary goal. */
enum class RaceKind { TEST_RACE, PRIMARY_GOAL }

/** A test race or the primary goal from the athlete's Goal (Feature-006). */
data class GoalRace(val kind: RaceKind, val race: RaceReference)

/**
 * LT after approving [proposal]: [ltHr] is the proposed LT HR or the current one, [maxHr] the max HR the zones are
 * calculated with. [zones] are the zones SVC-01 in Feature-002 will calculate; [problem] is the reason when they cannot
 * be calculated, and CMD-03 is therefore rejected.
 */
data class LtAfterApproval(
    val proposal: LtProposed,
    val ltHr: Int?,
    val ltPace: Int,
    val maxHr: Int,
    val zones: CalculatedZones?,
    val problem: String?,
)

/** The commands the athlete performs from VIEW-01 "Race result" and VIEW-02 "LT proposal". */
@Service
@Profile(Apps.ATHLETE)
class ApproveLtAfterRaceService(
    private val raceResults: RaceResults,
    private val goals: Goals,
    private val profiles: AthleteRunningProfiles,
    private val zonesCalculator: AthleteZonesCalculator,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {

    /**
     * CMD-01 "Record race result": AGG-01 Race → EVT-01 "Race result recorded" (US-01). SVC-01 "LT estimator" reacts
     * to EVT-01 and proposes an LT (CMD-02 → EVT-02), which VIEW-02 shows.
     *
     * The athlete picks a test race or the primary goal that has been run (date on or before [today]) and that does not
     * yet have a result (VIEW-01). Finishing time is whole seconds above 0, and average HR is optional and a whole number above 0.
     */
    fun recordRaceResult(athlete: Athlete, command: RecordRaceResult, today: LocalDate = LocalDate.now(clock)) {
        // Without consent to health data the health features are paused (Feature-016).
        consents.require(athlete)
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
     * CMD-03 "Approve LT": AGG-03 Athlete → EVT-03 "LT approved" (US-02). EVT-03 is the stimulus EVT-07 in Feature-002,
     * so Feature-002 SVC-01 "Athlete zones calculator" calculates the zones (CMD-04 → EVT-05).
     *
     * LT is only set when the athlete approves a proposal. If the proposal only has LT pace, the current LT HR is kept. If
     * the zones cannot be calculated from the new LT, CMD-03 is rejected before anything is stored, so EVT-03 is always followed by EVT-05.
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

    /** CMD-04 "Reject LT" → EVT-04 "LT rejected" (US-03): LT HR and LT pace stay as they are. */
    fun rejectLt(athlete: Athlete) {
        val profile = profiles.load(athlete)
        val proposal = profile.ltProposal ?: throw InvalidLtProposalException("There is no LT proposal to reject.")
        profiles.append(athlete, profile.version, LtRejected.TYPE, LtRejected(proposal.proposedLtHr, proposal.proposedLtPace, proposal.race))
    }

    /**
     * The athlete's LT and zones if [proposal] is approved (VIEW-02 shows how the zones change). Max HR is Feature-002's
     * Max HR or the default max HR from the athlete's age today, as when SVC-01 in Feature-002 calculates the zones.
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
         * The test races and the primary goal in [goal] in date order. "Run longer" has no race distance and is not a race
         * (Feature-006).
         */
        fun racesOf(goal: Goal): List<GoalRace> {
            val testRaces = goal.testRaces.map { GoalRace(RaceKind.TEST_RACE, RaceReference(it.distance, null, it.date)) }
            val primaryGoal = goal.primaryGoal?.takeIf { it.km() != null }
                ?.let { GoalRace(RaceKind.PRIMARY_GOAL, RaceReference(it.distance, it.distanceInKm, it.date)) }
            return (testRaces + listOfNotNull(primaryGoal)).sortedBy { it.race.date }
        }

        /** "the test race 5 km on Saturday 23 January 2027" or "the primary goal 7.5 km on …". */
        fun name(race: GoalRace): String =
            (if (race.kind == RaceKind.TEST_RACE) "the test race " else "the primary goal ") +
                "${ManageGoalsService.name(race.race.distance, race.race.distanceInKm)} on ${ManageGoalsService.date(race.race.date)}"

        private fun parseDate(value: String?): LocalDate? =
            value?.let { try { LocalDate.parse(it.trim()) } catch (e: DateTimeParseException) { null } }

        private fun wholeNumberAboveZero(value: BigDecimal): Int? =
            value.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }?.let { runCatching { it.intValueExact() }.getOrNull() }
    }
}
