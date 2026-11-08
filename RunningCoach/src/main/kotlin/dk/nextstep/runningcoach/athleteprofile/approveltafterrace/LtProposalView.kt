package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.PaceRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * Det, VIEW-02 "LT proposal" viser: [proposal] er det LT-forslag (EVT-02), der venter på atleten, eller null, når der
 * ikke er noget. [current] er atletens nuværende LT fra Feature-002. [thresholdActivities] er de gennemførte
 * threshold-workouts fra [thresholdActivitiesFrom] til og med [today] (de seneste 4 uger), som forslaget vises ved siden
 * af (reglen for VIEW-02 og CMD-03).
 */
data class LtProposalView(
    val today: LocalDate,
    val proposal: LtProposalDetails?,
    val current: CurrentLt?,
    val thresholdActivitiesFrom: LocalDate,
    val thresholdActivities: List<ThresholdActivity>,
)

/** Den nuværende LT (Feature-002): LT HR, LT pace (sekunder pr. km) og den max HR, zonerne bruger. */
data class CurrentLt(val ltHr: Int, val ltPace: Int, val estimated: Boolean, val maxHr: Int, val maxHrDefault: Boolean)

/**
 * Forslaget (AGG-02: Proposed LT HR og Proposed LT Pace) og det, der sker, hvis atleten godkender det. [proposedLtHr] er
 * null, når løbet ikke giver LT HR; så bevares den nuværende, og [ltHr] er LT HR efter godkendelsen. [ltHrChange] og
 * [ltPaceChange] er ændringen fra den nuværende LT (slag og sekunder pr. km; negativ pace er hurtigere); null uden en
 * nuværende LT. [zones] viser hver zone nu og efter godkendelsen. [problem] er begrundelsen, når zonerne ikke kan
 * beregnes, så CMD-03 afvises.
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
 * Løbet, forslaget kommer fra: AGG-01 Race med resultatet (EVT-01). [kind] er null, hvis løbet ikke længere står i
 * atletens Goal (Feature-006).
 */
data class RaceSummary(
    val kind: RaceKind?,
    val distance: GoalDistance,
    val distanceInKm: BigDecimal?,
    val date: LocalDate,
    val finishingTime: Int?,
    val averageHr: Int?,
)

/** En zone nu (seneste Feature-002 EVT-05) og efter godkendelsen. Null, hvor zonen ikke har puls eller pace. */
data class ZoneChange(
    val zone: ZoneName,
    val currentHr: HrRange?,
    val currentPace: PaceRange?,
    val proposedHr: HrRange?,
    val proposedPace: PaceRange?,
)

/**
 * En gennemført threshold-workout fra training planen (Feature-004): dato, titel og den planlagte pace og HR, og
 * Completed activity ([duration] i sekunder og [distance] i km), når atleten har tastet den.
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
class LtProposalViews(
    private val profiles: AthleteRunningProfiles,
    private val raceResults: RaceResults,
    private val goals: Goals,
    private val service: ApproveLtAfterRaceService,
    private val trainingPlans: TrainingPlans,
    private val completeWorkoutService: CompleteWorkoutService,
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
            thresholdActivities = thresholdActivities(from, today),
        )
    }

    /**
     * De gennemførte threshold-workouts i den aktuelle training plan fra [from] til og med [to]. Uden Garmin (Feature-008)
     * kendes kun workoutens planlagte pace og HR og den Completed activity, atleten selv har tastet (Feature-004 VIEW-05).
     */
    private fun thresholdActivities(from: LocalDate, to: LocalDate): List<ThresholdActivity> {
        val plan = trainingPlans.current() ?: return emptyList()
        val workouts = plan.workouts.filter { it.type == WorkoutType.THRESHOLD && plan.dateOf(it.week, it.day) in from..to }
        val completions = completeWorkoutService.completions(workouts.map { it.id })
        return workouts.filter { completions[it.id]?.completed == true }.map {
            val activity = completions[it.id]?.completedActivity
            ThresholdActivity(plan.dateOf(it.week, it.day), it.title, it.pace, it.hr, activity?.duration, activity?.distance)
        }.sortedBy { it.date }
    }

    companion object {
        /** "The threshold activities of the last weeks": de seneste 4 uger, i dag medregnet. */
        const val THRESHOLD_DAYS = 28L
    }
}
