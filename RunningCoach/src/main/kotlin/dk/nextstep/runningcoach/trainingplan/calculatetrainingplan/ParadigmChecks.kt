package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md
// The checks are in TrainingParadigme/Plan-rules.md, sections 12 and 13.

/** Requirement (the paradigm's safety rules) or goal (the paradigm's quality principles). */
enum class CheckKind { REQUIREMENT, GOAL }

/** Met, not met or not measured (R-111). */
enum class CheckStatus { MET, NOT_MET, NOT_MEASURED }

/** The result of one paradigm check: ID (K-xx), title, status, the weeks it applies to, and why. */
data class CheckResult(
    val id: String,
    val kind: CheckKind,
    val title: String,
    val paradigm: String,
    val status: CheckStatus,
    val weeks: List<Int> = emptyList(),
    val reason: String? = null,
)

/** Km in one zone. [zone] is null for steps without a zone (e.g. strides and race pace). */
data class ZoneKm(val zone: String?, val km: BigDecimal)

/** The distribution of the week's km over zones (R-113) and the share below LT1 in percent. */
data class WeekIntensity(val week: Int, val zones: List<ZoneKm>, val belowLt1Percent: Int)

/** Quality report (AGG-03, R-110 to R-114). */
data class QualityReport(
    val checks: List<CheckResult>,
    val repairs: List<String>,
    val notes: List<String>,
    val intensity: List<WeekIntensity>,
) {
    /** Requirements that are not met: the plan is recorded with a warning (R-97). */
    fun failedRequirements(): List<CheckResult> = checks.filter { it.kind == CheckKind.REQUIREMENT && it.status == CheckStatus.NOT_MET }
}

/**
 * The paradigm checks K-01 to K-27 (Plan-rules.md, section 12) for a training plan. A check that needs information the
 * plan does not have is *not measured*.
 */
class ParadigmChecks(
    private val plan: TrainingPlan,
    private val zones: ZoneValues,
    private val testRaces: List<TestRace>,
    private val availableDays: List<AvailableDay>?,
) {

    private val byDay: Map<Int, List<Workout>> = plan.workouts.groupBy { index(it) }
    private val weeks = plan.weeks.associateBy { it.number }

    /**
     * The report with all checks, [repairs] and [notes] from the calculation. [changed] is the number of workouts from the
     * start of the recalculation that have changed compared with the old plan (K-27), and [keptChanged] the kept workouts
     * that have changed anyway (K-12).
     */
    fun report(repairs: List<String>, notes: List<String>, changed: Int?, keptChanged: List<Int>): QualityReport {
        val checks = listOf(
            k01(), k02(), k03(), k04(), k05(), k06(), k07(), k08(), k09(), k10(), k11(), k12(keptChanged),
            k20(), k21(), k22(), k23(), k24(), k25(), k26(), k27(changed),
        )
        val notMeasured = listOf(
            "Not measured: the emphasis shifts toward the athlete's weaknesses (Phases: General phase) – weaknesses are not an input.",
            "Not measured: strength 2 × 20 min/week (Energy systems and workout types) – strength training is outside the solution.",
            "Not measured: signs of fatigue and overload (Recovery and adaptation) – requires data from completed workouts.",
        )
        // A week can be calculated several times during a repair (R-96); each repair and note appears only once.
        return QualityReport(checks, repairs.distinct(), (notes + notMeasured).distinct(), intensity())
    }

    // --- Requirements --------------------------------------------------------------------------------------------------

    private fun k01(): CheckResult {
        val counts = plan.weeks.filter { week -> plan.workouts.count { it.week == week.number && it.type in QUALITY } > 2 }.map { it.number }
        val consecutive = byDay.keys.sorted().filter { i -> hard(i) && hard(i - 1) }.map { it / 7 + 1 }
        val failed = (counts + consecutive).distinct().sorted()
        return check(
            "K-01", CheckKind.REQUIREMENT, "At most 2 quality workouts per week, never on consecutive days",
            "Intensity distribution and dosing; core principle 5", failed,
            "The week has more than 2 quality workouts or quality workouts on consecutive days.",
        )
    }

    private fun k02(): CheckResult {
        val failed = plan.workouts.filter { it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO }.filter { w ->
            val volume = weeks[w.week]?.volume?.toDouble() ?: return@filter false
            volume > 0 && thresholdKm(w) > volume * PlanRules.MAX_THRESHOLD_SHARE + 1e-9
        }.map { it.week }.distinct()
        return check(
            "K-02", CheckKind.REQUIREMENT, "The threshold work in a workout is at most ${percent(PlanRules.MAX_THRESHOLD_SHARE)} of weekly volume",
            "Intensity distribution and dosing", failed,
            "Km at threshold and in short threshold reps is above ${percent(PlanRules.MAX_THRESHOLD_SHARE)} of weekly volume.",
        )
    }

    /**
     * K-03: weekly volume is at most P-10 above the largest of the 4 preceding weeks. Deload weeks, the race week and weeks
     * with a test race neither count as a reference nor are checked: a test race's distance is the athlete's choice, not
     * progression. So the week after a deload week is compared with the week before the deload. 1 km is allowed for
     * rounding to whole km.
     */
    private fun k03(): CheckResult {
        val failed = mutableListOf<Int>()
        fun counts(week: Week) = !week.deload && !week.race && plan.workouts.none { it.week == week.number && it.type == WorkoutType.TEST_RACE }
        for (week in plan.weeks) {
            val volume = week.volume?.toDouble() ?: continue
            if (!counts(week)) continue
            val reference = plan.weeks.filter { it.number in week.number - 4 until week.number && counts(it) }
                .mapNotNull { it.volume?.toDouble() }.maxOrNull() ?: continue
            if (volume > reference * (1 + PlanRules.MAX_WEEKLY_INCREASE) + 1.0) failed += week.number
        }
        return check(
            "K-03", CheckKind.REQUIREMENT, "Weekly volume is at most ${percent(PlanRules.MAX_WEEKLY_INCREASE)} above the largest of the 4 preceding weeks",
            "Core principle 5; Recovery and adaptation", failed,
            "Weekly volume is more than ${percent(PlanRules.MAX_WEEKLY_INCREASE)} (+1 km for rounding) above the largest of the 4 preceding weeks.",
        )
    }

    /** K-04 (open decision 6: requirement or goal) is assessed as a goal. */
    private fun k04(): CheckResult {
        val failed = plan.weeks.zipWithNext().filter { (a, b) ->
            !a.deload && !b.deload && !b.race &&
                (b.volume ?: BigDecimal.ZERO) > (a.volume ?: BigDecimal.ZERO) && qualityMinutes(b.number) > qualityMinutes(a.number)
        }.map { it.second.number }
        return check(
            "K-04", CheckKind.GOAL, "Weekly volume and the length of quality workouts do not increase in the same week",
            "Core principle 5", failed,
            "Both weekly volume and the total time of quality workouts increase from the week before.",
        )
    }

    private fun k05(): CheckResult {
        val failed = mutableListOf<Int>()
        var run = 0
        for (week in plan.weeks) {
            run = if (week.deload || week.race || week.role == WeekRole.RUN_IN) 0 else run + 1
            if (run > PlanRules.LOAD_WEEKS_PER_BLOCK) failed += week.number
        }
        return check(
            "K-05", CheckKind.REQUIREMENT, "A deload week at least every ${PlanRules.WEEKS_PER_BLOCK}th week",
            "Recovery and adaptation", failed,
            "More than ${PlanRules.LOAD_WEEKS_PER_BLOCK} load weeks in a row without a deload.",
        )
    }

    private fun k06(): CheckResult {
        val failed = mutableListOf<Int>()
        for (race in plan.workouts.filter { it.type == WorkoutType.TEST_RACE || it.type == WorkoutType.RACE }) {
            val recovery = raceDistance(race)?.let { PlanRules.recovery(it, null) } ?: continue
            val i = index(race)
            val ok = (1..recovery.recoveryDays).all { d ->
                val after = byDay[i + d].orEmpty()
                if (d == 1) after.isEmpty() else after.all { it.type == WorkoutType.RECOVERY }
            } && (recovery.recoveryDays + 1 until recovery.firstQualityDay).none { d -> byDay[i + d].orEmpty().any { it.type in QUALITY } }
            if (!ok) failed += race.week
        }
        return check(
            "K-06", CheckKind.REQUIREMENT, "Recovery after test races and the goal race follows Training-Recovery.md",
            "Phases: Sharpening and taper; Training-Recovery.md", failed,
            "The days after the race have workouts that the recovery table does not allow.",
        )
    }

    private fun k07(): CheckResult {
        val long = plan.workouts.filter { it.type == WorkoutType.LONG_RUN }
        val failed = long.filter { w ->
            val minutes = w.totalTime ?: 0
            val aboveLt1 = runSteps(w).any { it.zone != null && it.zone !in BELOW_LT1 }
            minutes > PlanRules.MAX_LONG_RUN_MINUTES || aboveLt1
        }.map { it.week }
        return check(
            "K-07", CheckKind.REQUIREMENT, "The long run is below LT1 and under ${PlanRules.MAX_LONG_RUN_MINUTES / 60} hours",
            "Long run", failed,
            "The long run lasts more than 2 hours or has steps above LT1.",
        )
    }

    private fun k08(): CheckResult {
        val failed = plan.workouts.filter { it.type == WorkoutType.LONG_RUN }.filter { w ->
            byDay[index(w) + 1].orEmpty().any { it.type in QUALITY || it.type == WorkoutType.LONG_RUN }
        }.map { it.week }
        return check(
            "K-08", CheckKind.REQUIREMENT, "The day after the long run is neither a quality workout nor a long run",
            "Long run", failed,
            "The day after the long run has a quality workout or a long run.",
        )
    }

    private fun k09(): CheckResult {
        val title = "Every workout has a definition file, a type that matches the day, and a purpose"
        val paradigm = "Energy systems and workout types; core principle 4"
        if (plan.workouts.all { it.definition == null }) {
            return CheckResult("K-09", CheckKind.REQUIREMENT, title, paradigm, CheckStatus.NOT_MEASURED, reason = "The plan does not record the definition of its workouts.")
        }
        val focus = availableDays?.associate { it.day.value - 1 to it.focus }
        val failed = plan.workouts.filter { w ->
            w.definition == null || w.purpose.isBlank() || focus != null && !matches(w.type, focus[w.day])
        }.map { it.week }
        return check("K-09", CheckKind.REQUIREMENT, title, paradigm, failed, "A workout lacks a definition or purpose, or its type does not match the day's focus.")
    }

    private fun k10(): CheckResult {
        val failed = plan.workouts.filter { w ->
            runSteps(w).any { it.pace == null || it.hr == null } || w.steps.isEmpty()
        }.map { it.week }
        return check(
            "K-10", CheckKind.REQUIREMENT, "Every step has pace and heart rate from the current zones",
            "Core principle 3", failed,
            "A step lacks pace or heart rate.",
        )
    }

    private fun k11(): CheckResult {
        val title = "The plan ends with the race week and the goal race as the last workout"
        val goal = plan.primaryGoal
        if (goal == null || goal.distance == GoalDistance.RUN_LONGER) {
            return CheckResult("K-11", CheckKind.REQUIREMENT, title, "Phases: Sharpening and taper", CheckStatus.MET, reason = "The goal is \"Run longer\" or there is no goal.")
        }
        val last = plan.workouts.maxByOrNull { index(it) }
        val ok = plan.weeks.lastOrNull()?.race == true && last?.type == WorkoutType.RACE
        return check("K-11", CheckKind.REQUIREMENT, title, "Phases: Sharpening and taper", if (ok) emptyList() else listOf(plan.weeks.size), "The last week is not the race week, or the goal race is not the last workout.")
    }

    private fun k12(keptChanged: List<Int>): CheckResult = check(
        "K-12", CheckKind.REQUIREMENT, "Completed workouts and workouts before the start of the recalculation are unchanged",
        "– (plan integrity, R-92)", keptChanged.distinct(),
        "A workout that should have been kept has changed.",
    )

    // --- Goals ---------------------------------------------------------------------------------------------------------

    private fun k20(): CheckResult {
        val failed = plan.weeks.filter { it.phase != Phase.SHARPENING && !it.race }.filter { week ->
            val inWeek = plan.workouts.filter { it.week == week.number }
            val threshold = inWeek.any { it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO }
            val speed = inWeek.any { it.type == WorkoutType.SPEED || it.type == WorkoutType.TEST_RACE }
            val long = inWeek.any { it.type == WorkoutType.LONG_RUN }
            val strides = inWeek.any(::hasStrides)
            !(threshold && speed && long && strides)
        }.map { it.number }
        return check(
            "K-20", CheckKind.GOAL, "Diamond: threshold, speed, long run and strides every week in the general phase",
            "Core principle 2; Phases: General phase", failed,
            "The week lacks threshold/tempo, speed, long run or strides.",
        )
    }

    private fun k21(): CheckResult = CheckResult(
        "K-21", CheckKind.GOAL, "Race pace is introduced early in a low dose", "Phases: General phase", CheckStatus.NOT_MET,
        reason = "There are no definitions of race-pace workouts yet (R-54).",
    )

    private fun k22(): CheckResult {
        val sharpening = plan.weeks.filter { it.phase == Phase.SHARPENING }.map { it.number }
        val title = "From general to specific: each race-specific workout resembles the race more than the previous one"
        return if (sharpening.isEmpty()) {
            CheckResult("K-22", CheckKind.GOAL, title, "Core principle 1; Phases: Race-specific phase", CheckStatus.NOT_MEASURED, reason = "The plan has no sharpening.")
        } else {
            CheckResult(
                "K-22", CheckKind.GOAL, title, "Core principle 1; Phases: Race-specific phase", CheckStatus.NOT_MET, sharpening,
                "There are no definitions of race-specific workouts yet, so the sharpening uses the workouts of the general phase (R-54).",
            )
        }
    }

    private fun k23(): CheckResult {
        val failed = intensity().filter { it.belowLt1Percent < (PlanRules.MIN_SHARE_BELOW_LT1 * 100).roundToInt() }.map { it.week }
        return check(
            "K-23", CheckKind.GOAL, "At least ${percent(PlanRules.MIN_SHARE_BELOW_LT1)} of the week's km are below LT1",
            "Intensity distribution and dosing", failed,
            "The share of the week's km in the recovery and easy/long zones is below ${percent(PlanRules.MIN_SHARE_BELOW_LT1)}.",
        )
    }

    private fun k24(): CheckResult {
        val title = "Taper: volume down, intensity maintained"
        val raceWeek = plan.weeks.lastOrNull()?.takeIf { it.race }
            ?: return CheckResult("K-24", CheckKind.GOAL, title, "Phases: Sharpening and taper", CheckStatus.NOT_MEASURED, reason = "The plan has no race week.")
        val before = plan.weeks.getOrNull(plan.weeks.size - 2)
        val lower = before == null || (raceWeek.volume ?: BigDecimal.ZERO) < (before.volume ?: BigDecimal.ZERO)
        val quality = plan.workouts.any { it.week == raceWeek.number && it.type in QUALITY && it.type != WorkoutType.RACE }
        return check("K-24", CheckKind.GOAL, title, "Phases: Sharpening and taper", if (lower && quality) emptyList() else listOf(raceWeek.number), "The race week does not have lower volume than the week before, or it has no quality workout.")
    }

    private fun k25(): CheckResult {
        val failed = plan.weeks.filter { week -> plan.workouts.count { it.week == week.number && hasStrides(it) } < PlanRules.MIN_STRIDES_PER_WEEK }.map { it.number }
        return check(
            "K-25", CheckKind.GOAL, "Strides at least ${PlanRules.MIN_STRIDES_PER_WEEK} times per week",
            "Phases: Race-specific phase", failed,
            "The week has fewer than ${PlanRules.MIN_STRIDES_PER_WEEK} workouts with strides.",
        )
    }

    private fun k26(): CheckResult {
        val goal = plan.primaryGoal
        val goalKm = goal?.let { it.distance.km ?: it.distanceInKm }
        val title = "Test races in the last 8 weeks are not longer than the goal race"
        if (goal == null || goalKm == null) {
            return CheckResult("K-26", CheckKind.GOAL, title, "Phases: Sharpening and taper", CheckStatus.NOT_MEASURED, reason = "The goal has no distance.")
        }
        val failed = testRaces.filter { race ->
            val km = race.distance.km ?: return@filter false
            ChronoUnit.DAYS.between(race.date, goal.date) in 0 until 56 && km > goalKm
        }.mapNotNull { race -> plan.dayIndex(race.date).takeIf { it >= 0 }?.let { (it / 7 + 1).toInt() } }
        return check("K-26", CheckKind.GOAL, title, "Phases: Sharpening and taper", failed, "A test race in the last 8 weeks is longer than the goal race.")
    }

    private fun k27(changed: Int?): CheckResult = CheckResult(
        "K-27", CheckKind.GOAL, "Consistency: a recalculation changes as little as possible", "– (not in the paradigm; plan stability)",
        if (changed == null) CheckStatus.NOT_MEASURED else CheckStatus.MET,
        reason = if (changed == null) "First calculation of the plan." else "$changed workouts changed from the start of the recalculation.",
    )

    // --- Intensity (R-113) ---------------------------------------------------------------------------------------------

    private fun intensity(): List<WeekIntensity> = plan.weeks.map { week ->
        val km = linkedMapOf<String?, Double>()
        for (w in plan.workouts.filter { it.week == week.number }) {
            for ((step, times) in flatSteps(w)) km.merge(step.zone, stepKm(step) * times, Double::plus)
        }
        val total = km.values.sum()
        val below = km.filterKeys { it in BELOW_LT1 }.values.sum()
        WeekIntensity(
            week.number,
            ZONE_ORDER.filter { it in km }.map { ZoneKm(it, BigDecimal(km.getValue(it)).setScale(1, RoundingMode.HALF_UP)) },
            if (total > 0) (below / total * 100).roundToInt() else 0,
        )
    }

    private fun stepKm(step: Step): Double = distance(step) ?: (seconds(step)?.let { it / paceMid(step) } ?: 0.0)

    private fun paceMid(step: Step): Double {
        val values = PACE.findAll(step.pace.orEmpty()).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        return when {
            values.isEmpty() -> zones.ltPace + 135.0
            values.size == 1 -> values[0].toDouble()
            else -> (values[0] + values[1]) / 2.0
        }
    }

    // --- Helpers ------------------------------------------------------------------------------------------------------

    private fun check(id: String, kind: CheckKind, title: String, paradigm: String, failedWeeks: List<Int>, reason: String) =
        if (failedWeeks.isEmpty()) {
            CheckResult(id, kind, title, paradigm, CheckStatus.MET)
        } else {
            CheckResult(id, kind, title, paradigm, CheckStatus.NOT_MET, failedWeeks.distinct().sorted(), reason)
        }

    private fun hard(i: Int): Boolean = byDay[i].orEmpty().any { it.type in QUALITY }

    private fun index(w: Workout): Int = (w.week - 1) * 7 + w.day

    private fun qualityMinutes(week: Int): Int =
        plan.workouts.filter { it.week == week && (it.type == WorkoutType.SPEED || it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO) }.sumOf { it.totalTime ?: 0 }

    private fun matches(type: WorkoutType, focus: TrainingFocus?): Boolean = when (type) {
        WorkoutType.TEST_RACE, WorkoutType.RACE, WorkoutType.RECOVERY -> true
        // An easy run can replace a quality workout after a race or in a repair (R-71, R-96).
        WorkoutType.EASY -> true
        WorkoutType.SPEED -> focus == TrainingFocus.SPEED
        WorkoutType.THRESHOLD, WorkoutType.TEMPO -> focus == TrainingFocus.THRESHOLD_TEMPO
        WorkoutType.LONG_RUN -> focus == TrainingFocus.LONG_RUN
    }

    private fun raceDistance(race: Workout): GoalDistance? {
        val text = "${race.title} ${race.variant.orEmpty()}"
        return when {
            race.definition == "Training-MileTest.md" || text.contains("Mile", ignoreCase = true) -> GoalDistance.ONE_MILE
            text.contains("Half marathon") -> GoalDistance.HALF_MARATHON
            text.contains("Marathon") -> GoalDistance.MARATHON
            text.contains("Ultra") -> GoalDistance.ULTRA
            text.contains("10 km") -> GoalDistance.TEN_KM
            text.contains("5 km") -> GoalDistance.FIVE_KM
            else -> null
        }
    }

    companion object {
        /** Quality workouts (Plan-rules.md, Concepts). */
        val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO, WorkoutType.TEST_RACE, WorkoutType.RACE)

        private val BELOW_LT1 = setOf(ZoneName.RECOVERY.name, ZoneName.EASY_LONG.name)
        private val ZONE_ORDER: List<String?> = ZoneName.entries.map { it.name } + listOf(null)
        private val PACE = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])""")
        private val TIME = Regex("""^(\d+):(\d{2})(?::(\d{2}))?$""")
        private val DISTANCE = Regex("""^(\d+(?:[.,]\d+)?)\s*(m|km)$""")

        /** Km at threshold and in short threshold reps in [workout] (K-02, R-53). */
        fun thresholdKm(workout: Workout): Double = flatSteps(workout)
            .filter { (step, _) -> step.zone == ZoneName.THRESHOLD.name || step.zone == ZoneName.SHORT_THRESHOLD_PIECES.name }
            .sumOf { (step, times) -> times * (distance(step) ?: (seconds(step)?.let { s -> s / midOf(step) } ?: 0.0)) }

        private fun midOf(step: Step): Double {
            val values = PACE.findAll(step.pace.orEmpty()).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
            return if (values.size >= 2) (values[0] + values[1]) / 2.0 else values.firstOrNull()?.toDouble() ?: 300.0
        }

        /** All Activity steps with the number of times they are run (a repeat's steps [repeat] times). */
        private fun flatSteps(workout: Workout): List<Pair<Step, Int>> = workout.steps.flatMap { step ->
            if (step.steps != null) step.steps.map { it to (step.repeat ?: 1) } else listOf(step to 1)
        }

        private fun runSteps(workout: Workout): List<Step> = flatSteps(workout).map { it.first }.filter { it.kind != null }

        private fun hasStrides(workout: Workout): Boolean = workout.steps.any { it.note == "Strides" } ||
            workout.steps.any { step -> step.steps.orEmpty().any { it.note?.startsWith("Stride") == true } }

        private fun distance(step: Step): Double? = DISTANCE.matchEntire(step.duration.orEmpty().trim())?.let { m ->
            m.groupValues[1].replace(',', '.').toDouble() / if (m.groupValues[2] == "m") 1000.0 else 1.0
        }

        private fun seconds(step: Step): Double? = TIME.matchEntire(step.duration.orEmpty().trim())?.let { m ->
            val (a, b, c) = m.destructured
            if (c.isEmpty()) a.toInt() * 60.0 + b.toInt() else a.toInt() * 3600.0 + b.toInt() * 60 + c.toInt()
        }

        private fun percent(share: Double) = "${(share * 100).roundToInt()} %"
    }
}
