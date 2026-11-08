package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.Goal
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalRemoved
import dk.nextstep.runningcoach.athleteprofile.managegoals.PrimaryGoalSet
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRacesPlanned
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfile
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDaysSet
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.WeeklyDistanceSet
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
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
 * SVC-01 "Training plan engine": reagerer på stimuli fra Athlete Profile og udfører CMD-02 "Plan blocks and weeks" og
 * CMD-01 "Calculate workouts" → EVT-02 "Training plan updated".
 *
 * Stimuli: EVT-08 "Athlete zones calculated" (Feature-002 EVT-05, også efter en godkendt LT i Feature-007), EVT-06 "Weekly
 * distance set" (Feature-002 EVT-03), EVT-07 "Available days set" (Feature-002 EVT-04), EVT-09 "Primary goal set"
 * (Feature-006 EVT-02; også EVT-05 "Run longer"), EVT-10 "Test races planned" (Feature-006 EVT-03) og EVT-11 "Primary goal
 * removed" (Feature-006 EVT-04).
 *
 * SVC-01 læser stimuli i atletens streams i event store (`athlete-profile:<brugernavn>` og `goal:<brugernavn>`), så Athlete
 * Profile ikke kender Training Plan. Et stimulus er nyt, når det er gemt efter training planens seneste EVT-02 (eventenes
 * globale position). Training planen beregnes, når den læses ([reactToStimuli] kaldes af VIEW-01, før den vises), og kun
 * hvis der er nye stimuli. Web-appen udfører et Saves kommandoer én ad gangen og henter training planen bagefter, så
 * training planen beregnes én gang, efter det sidste af dem (B6: "If one save records several Events that trigger SVC-01,
 * the training plan is calculated once, after the last of them").
 */
@Service
class TrainingPlanEngine(
    private val trainingPlans: TrainingPlans,
    private val profiles: AthleteRunningProfiles,
    private val goals: Goals,
    private val eventStore: EventStore,
    private val completeWorkoutService: CompleteWorkoutService,
    private val clock: Clock,
) {

    /**
     * SVC-01 reagerer på de stimuli, der er kommet, siden [athlete]s training plan sidst blev beregnet, og gemmer EVT-02
     * "Training plan updated". [today] er dagens dato hos atleten; genberegningen starter mandagen efter. Returnerer true,
     * hvis EVT-02 blev gemt.
     *
     * Har atleten ingen training plan, gøres intet: at oprette training planen ved det første mål kræver, at blokke, uger
     * og workouts bygges fra bunden (resolved question 9). Er det primære mål lige fjernet, venter SVC-01, til "Run longer"
     * er sat ("When the primary goal is removed, the training plan is calculated after the default goal "Run longer" has
     * been set").
     */
    fun reactToStimuli(athlete: Athlete, today: LocalDate = LocalDate.now(clock)): Boolean {
        repeat(ATTEMPTS) { attempt ->
            val goalEvents = eventStore.readStream(Goals.streamId(athlete))
            if (goalEvents.lastOrNull()?.type == PrimaryGoalRemoved.TYPE) return false
            val stored = trainingPlans.ofAthlete(athlete)
            try {
                if (stored == null) {
                    // "Creates the training plan when the first primary goal is set" (SVC-01).
                    return create(athlete)
                }
                val lastStimulus = (
                    eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).filter { it.type in PROFILE_STIMULI } +
                        goalEvents.filter { it.type in GOAL_STIMULI }
                    ).maxOfOrNull { it.position } ?: return false
                if (lastStimulus <= stored.position) return false
                calculate(athlete, stored, today)
                return true
            } catch (e: WrongExpectedVersionException) {
                // En anden læsning beregnede training planen samtidig; den læses igen.
                if (attempt == ATTEMPTS - 1) throw e
            }
        }
        return false
    }

    /**
     * SVC-01 opretter atletens training plan, når det første primære mål er sat: CMD-02 og CMD-01 bygger den fra bunden
     * efter Plan-regler.md fra Plan start til målet → EVT-02. Returnerer false, når atleten intet primært mål har.
     */
    private fun create(athlete: Athlete): Boolean {
        val goal = goals.load(athlete)
        val primaryGoal = goal.primaryGoal ?: return false
        val start = goal.planStart ?: primaryGoal.planStart
        val id = "plan-" + UUID.nameUUIDFromBytes("${athlete.username}/$start".toByteArray(StandardCharsets.UTF_8)).toString().take(8)
        val profile = profiles.load(athlete)
        val build = builder(id, start, primaryGoal, goal, profile)
        val plan = build.build()
        val report = ParadigmChecks(plan, zones(profile), goal.testRaces, profile.availableDays).report(build.repairs, build.notes, changed = null, keptChanged = emptyList())
        trainingPlans.record(plan.copy(qualityReport = report), 0L, athlete)
        warn(plan.id, report)
        return true
    }

    /**
     * CMD-02 "Plan blocks and weeks" og CMD-01 "Calculate workouts" → EVT-02.
     *
     * Er det primære mål den importerede training plans eget løb (5 km lørdag 23. januar 2027), eller har atleten intet
     * primært mål, genberegnes den importerede 5k-2026 som før (resolved question 9). Ellers bygges training planen fra
     * bunden efter Plan-regler.md (resolved question 11), også når den allerede er bygget efter reglerne.
     *
     * "A recalculation starts the next Monday; the current week is not changed … Completed and past workouts are never
     * changed": dage før mandagen efter [today] og dage med en gennemført workout (Feature-004) beholder den nuværende
     * training plans workouts, og uger før den mandag beholder deres Volume og Label. Undtagelsen for skadestatus findes
     * ikke, fordi ingen feature har en skadestatus endnu.
     */
    private fun calculate(athlete: Athlete, stored: StoredTrainingPlan, today: LocalDate) {
        val current = stored.trainingPlan
        val imported = trainingPlans.imported(current.id) ?: current
        val goal = goals.load(athlete)
        val profile = profiles.load(athlete)
        val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val completed = completeWorkoutService.completions(current.workouts.map { it.id }).filterValues { it.completed }.keys
        val primaryGoal = goal.primaryGoal
        if (primaryGoal != null && (imported.weeks.any { it.role != null } || !isImportedRace(imported, primaryGoal))) {
            rebuild(athlete, stored, goal, primaryGoal, profile, nextMonday, completed)
            return
        }

        val zones = zones(profile)
        val planGoal = primaryGoal?.let { PrimaryGoal(it.distance, it.distanceInKm, it.date) }
        val calculation = CalculateWorkouts(imported, WorkoutZones(current = zones))
        val calculated = calculation.calculate(testRaces = testRaces(goal), primaryGoal = planGoal)

        val from = imported.dayIndex(nextMonday)
        val keptDays = current.workouts.filter { it.id in completed }.map(::index).toSet()
        fun kept(index: Int) = index < from || index in keptDays
        val workouts = (current.workouts.filter { kept(index(it)) } + calculated.filterNot { kept(index(it)) }).sortedBy(::index)

        val fromWeek = (Math.floorDiv(from, 7L) + 1).coerceAtLeast(1L).toInt()
        val plan = PlanBlocksAndWeeks.plan(imported, current, planGoal, workouts, fromWeek)
        val notes = calculation.unplaced.map { "Testløbet ${it.distance.label} ${it.date} har ingen definitionsfil i den importerede plan eller ligger uden for planen og er ikke placeret." }
        val report = ParadigmChecks(plan, zones, goal.testRaces, null)
            .report(emptyList(), notes, changed(current, plan, current.dateOf(1, 0).plusDays(from)), keptChanged(current, plan, from))
        trainingPlans.record(plan.copy(qualityReport = report), stored.version, athlete)
        if (calculation.unplaced.isNotEmpty()) {
            log.info("Training plan {}: testløb uden definitionsfil eller uden for planen er ikke placeret: {}", plan.id, calculation.unplaced)
        }
        warn(plan.id, report)
    }

    /**
     * Training planen bygget fra bunden efter Plan-regler.md fra Plan start til det primære mål, under samme ID, så
     * completion og streamen bevares. R-90 og R-92: pas før næste mandag og gennemførte pas bevares (efter dato), og uger før
     * næste mandag beholder Volume og Label.
     */
    private fun rebuild(
        athlete: Athlete,
        stored: StoredTrainingPlan,
        goal: Goal,
        primaryGoal: PrimaryGoalSet,
        profile: AthleteRunningProfile,
        nextMonday: LocalDate,
        completed: Set<String>,
    ) {
        val current = stored.trainingPlan
        val start = goal.planStart ?: current.start
        val build = builder(current.id, start, primaryGoal, goal, profile)
        val fresh = build.build()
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
        val workouts = (kept + fresh.workouts.filter { fresh.date(it) >= nextMonday && fresh.date(it) !in keptDates })
            .sortedWith(compareBy({ it.week }, { it.day }))
        val fromWeek = (ChronoUnit.DAYS.between(start, nextMonday).toInt() / 7 + 1).coerceAtLeast(1)
        val weeks = fresh.weeks.map { week ->
            val monday = fresh.dateOf(week.number, 0)
            val before = current.weeks.firstOrNull { current.dateOf(it.number, 0) == monday }
            if (week.number < fromWeek && before != null) {
                week.copy(volume = before.volume, label = before.label)
            } else {
                week.copy(
                    volume = workouts.filter { it.week == week.number && it.type != WorkoutType.MORNING_RUN }.mapNotNull { it.distance }
                        .fold(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP),
                )
            }
        }
        val plan = fresh.copy(weeks = weeks, workouts = workouts)
        val keptChanged = kept.filter { k -> current.workout(k.id)?.copy(week = k.week, day = k.day) != k }.map { it.week }
        val report = ParadigmChecks(plan, zones(profile), goal.testRaces, profile.availableDays)
            .report(build.repairs, build.notes, changed(current, plan, nextMonday), keptChanged)
        trainingPlans.record(plan.copy(qualityReport = report), stored.version, athlete)
        warn(plan.id, report)
    }

    private fun builder(id: String, start: LocalDate, primaryGoal: PrimaryGoalSet, goal: Goal, profile: AthleteRunningProfile) = BuildTrainingPlan(
        planId = id,
        start = start,
        goal = PlanGoal(primaryGoal.distance, primaryGoal.km()?.toDouble(), primaryGoal.date),
        testRaces = goal.testRaces,
        availableDays = profile.availableDays,
        weeklyKm = profile.weeklyDistance?.setScale(0, RoundingMode.HALF_UP)?.toInt(),
        zones = zones(profile),
    )

    /** Den importerede training plans eget løb: 5 km på løbets dato (Training-5KTest.md). */
    private fun isImportedRace(imported: TrainingPlan, goal: PrimaryGoalSet): Boolean {
        val race = imported.workouts.firstOrNull { it.type == WorkoutType.RACE && it.title == TrainingPlanImport.FIVE_KM_TEST } ?: return false
        return goal.distance == GoalDistance.FIVE_KM && imported.dateOf(race.week, race.day) == goal.date
    }

    /** K-27: pas fra [from], der er nye eller ændret i forhold til [old]. */
    private fun changed(old: TrainingPlan, new: TrainingPlan, from: LocalDate): Int {
        val before = old.workouts.associateBy { it.id }
        return new.workouts.count { w -> new.dateOf(w.week, w.day) >= from && before[w.id]?.copy(week = w.week, day = w.day) != w }
    }

    /** K-12: bevarede pas (før dag [from]), der alligevel er ændret. */
    private fun keptChanged(old: TrainingPlan, new: TrainingPlan, from: Long): List<Int> =
        old.workouts.filter { index(it) < from }.filter { w -> new.workout(w.id) != w }.map { it.week }

    private fun zones(profile: AthleteRunningProfile): ZoneValues = profile.zones?.let(::zoneValues) ?: ZoneValues.IMPORTED_PLAN

    /** R-97: en plan, der bryder et krav, gemmes med en advarsel i kvalitetsrapporten; den logges også. */
    private fun warn(planId: String, report: QualityReport) {
        val failed = report.failedRequirements()
        if (failed.isNotEmpty()) log.warn("Training plan {}: krav ikke opfyldt: {}", planId, failed.map { "${it.id} uge ${it.weeks}" })
    }

    /** Testløbene fra Manage goals, når atleten har et primært mål; ellers null, så den importerede plans testløb bliver. */
    private fun testRaces(goal: Goal) = goal.testRaces.takeIf { goal.primaryGoal != null }

    private fun zoneValues(zones: AthleteZonesCalculated) = ZoneValues(zones.ltHr, zones.ltPace, zones.maxHr, zones.zones)

    private fun index(workout: Workout): Int = (workout.week - 1) * 7 + workout.day

    private companion object {
        const val ATTEMPTS = 3

        /** Feature-002 EVT-05, EVT-03 og EVT-04 (stimuli EVT-08, EVT-06 og EVT-07). */
        val PROFILE_STIMULI = setOf(AthleteZonesCalculated.TYPE, WeeklyDistanceSet.TYPE, AvailableDaysSet.TYPE)

        /** Feature-006 EVT-02/EVT-05, EVT-03 og EVT-04 (stimuli EVT-09, EVT-10 og EVT-11). */
        val GOAL_STIMULI = setOf(PrimaryGoalSet.TYPE, TestRacesPlanned.TYPE, PrimaryGoalRemoved.TYPE)

        val log = LoggerFactory.getLogger(TrainingPlanEngine::class.java)
    }
}
