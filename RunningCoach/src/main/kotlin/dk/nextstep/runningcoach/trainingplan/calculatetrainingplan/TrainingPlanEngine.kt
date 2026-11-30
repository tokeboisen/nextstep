package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goal
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.PlanStartSet
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalRemoved
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalSet
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRacesPlanned
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfile
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDaysSet
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistanceCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistanceSet
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistanceSource
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.trainingplan.completeworkout.WorkoutCompletions
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * SVC-01 "Training plan engine": reacts to stimuli from Athlete Profile and performs CMD-02 "Plan blocks and weeks" and
 * CMD-01 "Calculate workouts" → EVT-02 "Training plan updated". The training plan is always built from scratch following
 * TrainingParadigme/Plan-rules.md and checked against the paradigm (resolved question 11, version 32).
 *
 * Stimuli: EVT-08 "Athlete zones calculated" (Feature-002 EVT-05, also after an approved LT in Feature-007), EVT-06 "Weekly
 * distance set" (Feature-002 EVT-03), EVT-07 "Available days set" (Feature-002 EVT-04), EVT-09 "Primary goal set"
 * (Feature-006 EVT-02; also EVT-05 "Run longer"), EVT-10 "Test races planned" (Feature-006 EVT-03), EVT-11 "Primary goal
 * removed" (Feature-006 EVT-04) and EVT-12 "Plan start set" (Feature-006 EVT-06).
 *
 * SVC-01 reads stimuli in the athlete's streams in the event store (`athlete-profile:<username>` and `goal:<username>`), so
 * Athlete Profile does not know Training Plan. A stimulus is new when it is recorded after the training plan's latest
 * EVT-02 (the events' global position). The training plan is calculated when it is read ([reactToStimuli] is called by
 * VIEW-01 before it is shown), and only if there are new stimuli. The web app performs a Save's commands one at a time and
 * fetches the training plan afterwards, so the training plan is calculated once, after the last of them (B6: "If one save
 * records several Events that trigger SVC-01, the training plan is calculated once, after the last of them").
 */
@Service
@Profile(Apps.COACH)
class TrainingPlanEngine(
    private val trainingPlans: TrainingPlans,
    private val profiles: AthleteRunningProfiles,
    private val goals: Goals,
    private val eventStore: EventStore,
    private val workoutCompletions: WorkoutCompletions,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {

    /**
     * SVC-01 reacts to the stimuli that have arrived since [athlete]'s training plan was last calculated, and records
     * EVT-02 "Training plan updated". [today] is today's date for the athlete; a recalculation starts the following Monday.
     * Returns true if EVT-02 was recorded.
     *
     * If the athlete has no training plan, it is created when the primary goal is set ("Creates the training plan when the
     * first primary goal is set"). A training plan requires a primary goal, zones, available days and a weekly distance
     * ([missing]); if anything is missing, nothing is done. If the primary goal has just been removed, SVC-01 waits until
     * "Run longer" has been set ("When the primary goal is removed, the training plan is calculated after the default goal
     * "Run longer" has been set").
     */
    fun reactToStimuli(athlete: Athlete, today: LocalDate = LocalDate.now(clock)): Boolean {
        // Without consent to health data SVC-01 does not calculate; the plan stays as it was (Feature-016).
        if (!consents.consented(athlete)) return false
        repeat(ATTEMPTS) { attempt ->
            val goalEvents = eventStore.readStream(Goals.streamId(athlete))
            if (goalEvents.lastOrNull()?.type == PrimaryGoalRemoved.TYPE) return false
            val stored = trainingPlans.ofAthlete(athlete)
            if (stored != null) {
                val lastStimulus = (
                    eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).filter { it.type in PROFILE_STIMULI } +
                        goalEvents.filter { it.type in GOAL_STIMULI }
                    ).maxOfOrNull { it.position } ?: return false
                if (lastStimulus <= stored.position) return false
            }
            val goal = goals.load(athlete)
            val profile = profiles.load(athlete)
            if (missing(goal, profile).isNotEmpty()) return false
            try {
                calculate(athlete, stored, goal, profile, today)
                return true
            } catch (e: WrongExpectedVersionException) {
                // Another read calculated the training plan at the same time; it is read again.
                if (attempt == ATTEMPTS - 1) throw e
            }
        }
        return false
    }

    /** What the athlete is missing before SVC-01 can build a training plan: primary goal, zones, available days and weekly distance. */
    fun missing(athlete: Athlete): List<String> = missing(goals.load(athlete), profiles.load(athlete))

    private fun missing(goal: Goal, profile: AthleteRunningProfile): List<String> = PlanPrerequisites.missing(goal, profile)

    /**
     * CMD-02 and CMD-01 build the training plan from Plan start to the primary goal following Plan-rules.md → EVT-02, under
     * the same ID, so completion and the stream are kept. R-90 and R-92: workouts before next Monday and completed workouts
     * are kept (by date), and weeks before next Monday keep Volume and Label. R-90a: when Plan start moves, the days
     * before the old Plan start are new and are built, also in the current week, and workouts before the new Plan start
     * are left out. The exception for injury status does not exist, because no feature has an injury status yet.
     */
    private fun calculate(athlete: Athlete, stored: StoredTrainingPlan?, goal: Goal, profile: AthleteRunningProfile, today: LocalDate) {
        val primaryGoal = checkNotNull(goal.primaryGoal)
        val current = stored?.trainingPlan
        val start = goal.planStart ?: primaryGoal.planStart
        val id = current?.id ?: ("plan-" + UUID.nameUUIDFromBytes("${athlete.username}/$start".toByteArray(StandardCharsets.UTF_8)).toString().take(8))
        val zones = zoneValues(checkNotNull(profile.zones))
        val (startVolume, startKm) = startVolume(current, start, primaryGoal, profile, today)
        val build = BuildTrainingPlan(
            planId = id,
            start = start,
            goal = PlanGoal(primaryGoal.distance, primaryGoal.km()?.toDouble(), primaryGoal.date),
            testRaces = goal.testRaces,
            days = checkNotNull(profile.availableDays),
            startKm = startKm,
            zones = zones,
        )
        val fresh = build.build().copy(startVolume = startVolume, startVolumeEnteredAt = profile.weeklyDistanceEnteredAt)
        if (current == null) {
            val report = ParadigmChecks(fresh, zones, goal.testRaces, profile.availableDays).report(build.repairs, build.notes, changed = null, keptChanged = emptyList())
            trainingPlans.record(fresh.copy(qualityReport = report), 0L, athlete)
            warn(fresh.id, report)
            return
        }

        val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val completed = workoutCompletions.completions(current.workouts.map { it.id }).filterValues { it.completed }.keys
        val end = fresh.end()
        fun TrainingPlan.date(w: Workout): LocalDate = dateOf(w.week, w.day)

        val kept = current.workouts.filter { w ->
            val date = current.date(w)
            (date < nextMonday || w.id in completed) && !date.isBefore(start) && !date.isAfter(end)
        }.map { w ->
            val index = ChronoUnit.DAYS.between(start, current.date(w)).toInt()
            w.copy(week = index / 7 + 1, day = index % 7)
        }
        val keptDates = kept.map { fresh.date(it) }.toSet()
        val workouts = (kept + fresh.workouts.filter { (fresh.date(it) >= nextMonday || fresh.date(it) < current.start) && fresh.date(it) !in keptDates })
            .sortedWith(compareBy({ it.week }, { it.day }))
        val fromWeek = (ChronoUnit.DAYS.between(start, nextMonday).toInt() / 7 + 1).coerceAtLeast(1)
        val weeks = fresh.weeks.map { week ->
            val monday = fresh.dateOf(week.number, 0)
            val before = current.weeks.firstOrNull { current.dateOf(it.number, 0) == monday }
            if (week.number < fromWeek && before != null) {
                week.copy(volume = before.volume, label = before.label)
            } else {
                week.copy(
                    volume = workouts.filter { it.week == week.number && it.type != WorkoutType.RECOVERY }.mapNotNull { it.distance }
                        .fold(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP),
                )
            }
        }
        val plan = fresh.copy(weeks = weeks, workouts = workouts)
        val keptChanged = kept.filter { k -> current.workout(k.id)?.copy(week = k.week, day = k.day) != k }.map { it.week }
        val report = ParadigmChecks(plan, zones, goal.testRaces, profile.availableDays)
            .report(build.repairs, build.notes, changed(current, plan, nextMonday), keptChanged)
        trainingPlans.record(plan.copy(qualityReport = report), checkNotNull(stored).version, athlete)
        warn(plan.id, report)
    }

    /**
     * R-20 and R-27: the locked start volume, and the start volume the plan is built from. The start volume is set from the
     * weekly distance when the plan is first built, when Plan start or the primary goal changes, or when the athlete has
     * entered a weekly distance since; otherwise it stays locked. When the weekly distance is calculated and the athlete
     * has run less than `P-16` of the planned volume in each of the latest `P-17` complete weeks, the plan is built from
     * the calculated weekly distance – never higher than the locked start volume.
     */
    private fun startVolume(
        current: TrainingPlan?,
        start: LocalDate,
        goal: PrimaryGoalSet,
        profile: AthleteRunningProfile,
        today: LocalDate,
    ): Pair<Int, Int> {
        val weekly = checkNotNull(profile.weeklyDistance).setScale(0, RoundingMode.HALF_UP).toInt()
        val goalChanged = current?.primaryGoal?.let {
            it.distance != goal.distance || it.date != goal.date || it.distanceInKm?.toDouble() != goal.distanceInKm?.toDouble()
        } ?: true
        val unlocked = current == null || current.start != start || goalChanged || current.startVolumeEnteredAt != profile.weeklyDistanceEnteredAt
        if (unlocked) return weekly to weekly
        val locked = current.startVolume ?: current.weeks.firstOrNull()?.volume?.setScale(0, RoundingMode.HALF_UP)?.toInt() ?: weekly
        if (profile.weeklyDistanceSource != WeeklyDistanceSource.CALCULATED || weekly >= locked) return locked to locked
        return locked to if (behind(current, today)) weekly else locked
    }

    /** R-27: the run km were below `P-16` of the planned volume in each of the latest `P-17` complete weeks. */
    private fun behind(plan: TrainingPlan, today: LocalDate): Boolean {
        val currentMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val complete = plan.weeks.filter { plan.dateOf(it.number, 0) < currentMonday && it.volume != null }.takeLast(PlanRules.ADAPT_WEEKS)
        if (complete.size < PlanRules.ADAPT_WEEKS) return false
        val completions = workoutCompletions.completions(plan.workouts.map { it.id })
        val run = WeeklyDistance.completeWeeks(plan, completions, today).toMap()
        return complete.all { week ->
            (run[week.number] ?: BigDecimal.ZERO) < checkNotNull(week.volume).multiply(PlanRules.ADAPT_SHARE)
        }
    }

    /** K-27: workouts from [from] that are new or changed compared with [old]. */
    private fun changed(old: TrainingPlan, new: TrainingPlan, from: LocalDate): Int {
        val before = old.workouts.associateBy { it.id }
        return new.workouts.count { w -> new.dateOf(w.week, w.day) >= from && before[w.id]?.copy(week = w.week, day = w.day) != w }
    }

    /** R-97: a plan that breaks a requirement is recorded with a warning in the quality report; it is also logged. */
    private fun warn(planId: String, report: QualityReport) {
        val failed = report.failedRequirements()
        if (failed.isNotEmpty()) log.warn("Training plan {}: requirements not met: {}", planId, failed.map { "${it.id} week ${it.weeks}" })
    }

    private fun zoneValues(zones: AthleteZonesCalculated) = ZoneValues(zones.ltHr, zones.ltPace, zones.maxHr, zones.zones)

    private companion object {
        const val ATTEMPTS = 3

        /** Feature-002 EVT-05, EVT-03, EVT-04 and EVT-06 (stimuli EVT-08, EVT-06, EVT-07 and EVT-13). */
        val PROFILE_STIMULI = setOf(AthleteZonesCalculated.TYPE, WeeklyDistanceSet.TYPE, AvailableDaysSet.TYPE, WeeklyDistanceCalculated.TYPE)

        /** Feature-006 EVT-02/EVT-05, EVT-03, EVT-04 and EVT-06 (stimuli EVT-09, EVT-10, EVT-11 and EVT-12). */
        val GOAL_STIMULI = setOf(PrimaryGoalSet.TYPE, TestRacesPlanned.TYPE, PrimaryGoalRemoved.TYPE, PlanStartSet.TYPE)

        val log = LoggerFactory.getLogger(TrainingPlanEngine::class.java)
    }
}
