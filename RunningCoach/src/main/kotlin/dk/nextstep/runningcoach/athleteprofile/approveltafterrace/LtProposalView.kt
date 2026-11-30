package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.PaceRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletions
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * What VIEW-02 "LT proposal" shows: [proposal] is the LT proposal (EVT-02) waiting for the athlete, or null when there
 * is none. [current] is the athlete's current LT from Feature-002. [thresholdActivities] are the completed
 * threshold workouts from [thresholdActivitiesFrom] up to and including [today] (the last 4 weeks), which the proposal is
 * shown next to (the rule for VIEW-02 and CMD-03).
 */
data class LtProposalView(
    val today: LocalDate,
    val proposal: LtProposalDetails?,
    val current: CurrentLt?,
    val thresholdActivitiesFrom: LocalDate,
    val thresholdActivities: List<ThresholdActivity>,
)

/** The current LT (Feature-002): LT HR, LT pace (seconds per km) and the max HR the zones use. */
data class CurrentLt(val ltHr: Int, val ltPace: Int, val estimated: Boolean, val maxHr: Int, val maxHrDefault: Boolean)

/**
 * The proposal (AGG-02: Proposed LT HR and Proposed LT Pace) and what happens if the athlete approves it. [proposedLtHr]
 * is null when the race gives no LT HR; then the current one is kept, and [ltHr] is LT HR after approval. [ltHrChange] and
 * [ltPaceChange] are the change from the current LT (beats and seconds per km; negative pace is faster); null without a
 * current LT. [zones] shows each zone now and after approval. [problem] is the reason when the zones cannot be
 * calculated, so CMD-03 is rejected.
 */
data class LtProposalDetails(
    val race: RaceSummary,
    val proposedLtHr: Int?,
    val proposedLtPace: Int,
    val ltHr: Int?,
    val ltPace: Int,
    val maxHr: Int,
    val ltHrChange: Int?,
    val ltPaceChange: Int?,
    val zones: List<ZoneChange>,
    val problem: String?,
)

/**
 * The race the proposal comes from: AGG-01 Race with the result (EVT-01). [kind] is null if the race is no longer in
 * the athlete's Goal (Feature-006).
 */
data class RaceSummary(
    val kind: RaceKind?,
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val finishingTime: Int?,
    val averageHr: Int?,
)

/** A zone now (latest Feature-002 EVT-05) and after approval. Null where the zone has no heart rate or pace. */
data class ZoneChange(
    val zone: ZoneName,
    val currentHr: HrRange?,
    val currentPace: PaceRange?,
    val proposedHr: HrRange?,
    val proposedPace: PaceRange?,
)

/**
 * A completed threshold workout from the training plan (Feature-004): date, title and the planned pace and HR, and
 * Completed activity ([duration] in seconds and [distance] in km) when the athlete has entered it.
 */
data class ThresholdActivity(
    val date: LocalDate,
    val title: String,
    val pace: String,
    val hr: String,
    val duration: Long?,
    val distance: BigDecimal?,
)

@Service
@Profile(Apps.ATHLETE)
class LtProposalViews(
    private val profiles: AthleteRunningProfiles,
    private val raceResults: RaceResults,
    private val goals: Goals,
    private val service: ApproveLtAfterRaceService,
    private val trainingPlans: TrainingPlans,
    private val workoutCompletions: WorkoutCompletions,
) {

    fun view(athlete: Athlete, today: LocalDate): LtProposalView {
        val profile = profiles.load(athlete)
        val lt = profile.lt
        val proposal = profile.ltProposal?.let { proposed ->
            val after = service.afterApproval(athlete, profile, proposed)
            val result = raceResults.load(athlete).result(proposed.race)
            val kind = ApproveLtAfterRaceService.racesOf(goals.load(athlete)).firstOrNull { it.race == proposed.race }?.kind
            val current = profile.zones?.zones.orEmpty().associateBy { it.zone }
            val proposedZones = after.zones?.zones.orEmpty().associateBy { it.zone }
            LtProposalDetails(
                race = RaceSummary(kind, proposed.race.distance, proposed.race.distanceInKm, proposed.race.date, result?.finishingTime, result?.averageHr),
                proposedLtHr = proposed.proposedLtHr,
                proposedLtPace = proposed.proposedLtPace,
                ltHr = after.ltHr,
                ltPace = after.ltPace,
                maxHr = after.maxHr,
                ltHrChange = lt?.let { now -> after.ltHr?.let { it - now.ltHr } },
                ltPaceChange = lt?.let { after.ltPace - it.ltPace },
                zones = ZoneName.entries.filter { it in current || it in proposedZones }.map {
                    ZoneChange(it, current[it]?.hr, current[it]?.pace, proposedZones[it]?.hr, proposedZones[it]?.pace)
                },
                problem = after.problem,
            )
        }
        val from = today.minusDays(THRESHOLD_DAYS - 1)
        return LtProposalView(
            today = today,
            proposal = proposal,
            current = lt?.let {
                val maxHr = it.maxHr ?: profile.zones?.maxHr
                maxHr?.let { max -> CurrentLt(it.ltHr, it.ltPace, it.estimated, max, it.maxHr == null) }
            },
            thresholdActivitiesFrom = from,
            thresholdActivities = thresholdActivities(athlete, from, today),
        )
    }

    /**
     * The completed threshold workouts in the current training plan from [from] up to and including [to]. Without Garmin
     * (Feature-008) only the workout's planned pace and HR and the Completed activity the athlete has entered are known
     * (Feature-004 VIEW-05).
     */
    private fun thresholdActivities(athlete: Athlete, from: LocalDate, to: LocalDate): List<ThresholdActivity> {
        val plan = trainingPlans.ofAthlete(athlete)?.trainingPlan ?: return emptyList()
        val workouts = plan.workouts.filter { it.type == WorkoutType.THRESHOLD && plan.dateOf(it.week, it.day) in from..to }
        val completions = workoutCompletions.completions(workouts.map { it.id })
        return workouts.filter { completions[it.id]?.completed == true }.map {
            val activity = completions[it.id]?.completedActivity
            ThresholdActivity(plan.dateOf(it.week, it.day), it.title, it.pace, it.hr, activity?.duration, activity?.distance)
        }.sortedBy { it.date }
    }

    companion object {
        /** "The threshold activities of the last weeks": the last 4 weeks, including today. */
        const val THRESHOLD_DAYS = 28L
    }
}
