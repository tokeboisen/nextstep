package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedStepRef
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedPeriod
import dk.nextstep.runningcoach.trainingplan.completeworkout.FileCompletedActivity
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.roundToInt

// Bounded context Coaching, use case "Coach feedback on completed workout":
// ProducktOwner/contexts/coaching/features/Feature-012-coach-feedback-on-completed-workout.md
// The rules are TrainingParadigme/Feedback-rules.md, sections 3a (F-80 – F-88) and 5 (F-90 – F-95).

/** A measurement the rules calculated, e.g. `P4.paceDeltaSecPerKm` = `-8` (Feedback-rules.md, Terms). The AI only quotes these. */
data class Measurement(val key: String, val value: String)

enum class StimulusAchieved { YES, PARTLY, NO }

enum class Pacing { EVEN, NEGATIVE_SPLIT, FAST_START, FADED, ERRATIC }

enum class RepetitionAssessment { ON_TARGET, TOO_FAST, TOO_SLOW, HR_TOO_HIGH, MISSING }

enum class RecoveryAssessment { ENOUGH, TOO_SHORT, TOO_FAST, NOT_ASSESSED }

/** One repetition: its planned step, the period it was matched to (P1, P2, …), the assessment and the pace against the target. */
data class RepetitionResult(
    val stepRef: String,
    val periodRef: String?,
    val assessment: RepetitionAssessment,
    val paceDeltaSecPerKm: Int?,
    val averageHr: Int?,
)

/** The rules' assessment of a quality workout from its periods (F-80 – F-84, F-88). */
data class QualityAssessment(
    val stimulusAchieved: StimulusAchieved,
    val pacing: Pacing,
    val repetitions: List<RepetitionResult>,
    val recoveries: RecoveryAssessment,
)

/** What the periods and running dynamics add to the assessment. */
data class PeriodAssessment(val findings: List<Finding>, val measurements: List<Measurement>, val quality: QualityAssessment?)

/** Feedback-rules.md sections 3a and 5: the criteria that need an activity file. */
object PeriodAssessor {

    private const val FP_10_PACE_TOLERANCE = 5
    private const val FP_11_MAX_HR_ABOVE_LT = 5
    private const val FP_15_SPREAD = 6
    private const val FP_16_HR_DROP = 20
    private const val FP_17_HR_DRIFT = 0.05
    private const val FP_18_STIMULUS_YES = 0.80
    private const val FP_19_STIMULUS_PARTLY = 0.50
    private const val FP_31_COMPARABLE_PACE = 10
    private const val FP_32_FLAT = 0.02
    private const val FP_33_CADENCE_DROP = 5
    private const val FP_34_CONTACT_RISE = 15
    private const val FP_35_BASELINE_RUNS = 5
    private const val FP_36_BASELINE_DEVIATION = 0.05
    private val FP_37_BALANCE = BigDecimal("2.0")
    private const val FP_38_IMBALANCED_RUNS = 3

    private val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO)
    private val RACES = setOf(WorkoutType.TEST_RACE, WorkoutType.RACE)

    fun periodRef(index: Int) = "P${index + 1}"

    /**
     * [baseline] is the athlete's earlier easy runs and long runs from activity files, newest first (F-91, F-92).
     */
    fun assess(type: WorkoutType, steps: List<PlannedStepRef>, file: FileCompletedActivity, ltHr: Int?, baseline: List<FileCompletedActivity>): PeriodAssessment {
        val findings = mutableListOf<Finding>()
        val measurements = mutableListOf<Measurement>()
        val refs = file.periods.withIndex().associate { (i, p) -> p to periodRef(i) }
        // The quality section needs periods matched to the planned steps; periods in thirds cannot show each repetition.
        val matched = file.periods.any { it.plannedStep != null }
        val quality = if (type in QUALITY && matched) quality(type, steps, file, ltHr, refs, findings, measurements) else null
        if (type == WorkoutType.TEMPO || type == WorkoutType.EASY || type == WorkoutType.LONG_RUN) drift(type, file, findings, measurements)
        if (type in RACES) racePacing(file, findings, measurements)
        if (file.hasRunningDynamics()) runningForm(type, file, baseline, findings, measurements)
        return PeriodAssessment(findings, measurements, quality)
    }

    private fun quality(
        type: WorkoutType,
        steps: List<PlannedStepRef>,
        file: FileCompletedActivity,
        ltHr: Int?,
        refs: Map<CompletedPeriod, String>,
        findings: MutableList<Finding>,
        measurements: MutableList<Measurement>,
    ): QualityAssessment {
        // The repetitions; a tempo run without repeats has its run step as the one "repetition".
        val reps = steps.filter { it.kind == StepKind.RUN && it.repetition != null }.ifEmpty { steps.filter { it.kind == StepKind.RUN } }
        val byStep = file.periods.filter { it.plannedStep != null }.associateBy { it.plannedStep!! }
        val results = reps.map { step ->
            val period = byStep[step.ref]
            if (period == null) {
                RepetitionResult(step.ref, null, RepetitionAssessment.MISSING, null, null)
            } else {
                val ref = refs.getValue(period)
                val delta = paceDelta(period.averagePace, step.pace)
                delta?.let { measurements += Measurement("$ref.paceDeltaSecPerKm", "$it") }
                period.averagePace?.let { measurements += Measurement("$ref.paceSecPerKm", "$it") }
                period.averageHr?.let { measurements += Measurement("$ref.avgHr", "$it") }
                period.maxHr?.let { measurements += Measurement("$ref.maxHr", "$it") }
                val assessment = when {
                    delta != null && delta < -FP_10_PACE_TOLERANCE -> RepetitionAssessment.TOO_FAST
                    delta != null && delta > FP_10_PACE_TOLERANCE -> RepetitionAssessment.TOO_SLOW
                    step.hrHigh != null && period.averageHr != null && period.averageHr > step.hrHigh -> RepetitionAssessment.HR_TOO_HIGH
                    else -> RepetitionAssessment.ON_TARGET
                }
                RepetitionResult(step.ref, ref, assessment, delta, period.averageHr)
            }
        }
        val done = results.filter { it.assessment != RepetitionAssessment.MISSING }
        measurements += Measurement("repsTotal", "${reps.size}")
        measurements += Measurement("repsRun", "${done.size}")
        measurements += Measurement("repsOnTarget", "${results.count { it.assessment == RepetitionAssessment.ON_TARGET }}")

        // F-80: each repetition's pace.
        val fast = results.filter { it.assessment == RepetitionAssessment.TOO_FAST }
        val slow = results.filter { it.assessment == RepetitionAssessment.TOO_SLOW }
        when {
            fast.isNotEmpty() -> findings += Finding("F-80", "Pace of each repetition", "± $FP_10_PACE_TOLERANCE s/km of the target",
                fast.joinToString(", ") { "${it.periodRef} ${signed(it.paceDeltaSecPerKm)} s/km" }, Assessment.TOO_HARD,
                "${fast.size} of ${reps.size} repetitions were faster than the target (${fast.joinToString(", ") { "${it.stepRef}: ${signed(it.paceDeltaSecPerKm)} s/km" }}).")
            slow.isNotEmpty() -> findings += Finding("F-80", "Pace of each repetition", "± $FP_10_PACE_TOLERANCE s/km of the target",
                slow.joinToString(", ") { "${it.periodRef} ${signed(it.paceDeltaSecPerKm)} s/km" }, Assessment.TOO_EASY,
                "${slow.size} of ${reps.size} repetitions were slower than the target (${slow.joinToString(", ") { "${it.stepRef}: ${signed(it.paceDeltaSecPerKm)} s/km" }}).")
            done.isNotEmpty() && done.all { it.paceDeltaSecPerKm != null } -> findings += Finding("F-80", "Pace of each repetition",
                "± $FP_10_PACE_TOLERANCE s/km of the target", "all on target", Assessment.GOOD, "Every repetition was run at the target pace.")
        }

        // F-81: HR of each repetition and max HR against LT HR.
        val highHr = results.filter { it.assessment == RepetitionAssessment.HR_TOO_HIGH }
        if (highHr.isNotEmpty()) {
            findings += Finding("F-81", "HR of each repetition", "within the step's HR zone", highHr.joinToString(", ") { "${it.periodRef} ${it.averageHr}" },
                Assessment.TOO_HARD, "HR was above the zone in ${highHr.size} repetitions (${highHr.joinToString(", ") { "${it.stepRef}: ${it.averageHr} bpm" }}).")
        }
        if (ltHr != null) {
            val maxRep = done.mapNotNull { r -> byStep[r.stepRef]?.maxHr?.let { r to it } }.maxByOrNull { it.second }
            if (maxRep != null && maxRep.second > ltHr + FP_11_MAX_HR_ABOVE_LT) {
                findings += Finding("F-81", "Max HR of the repetitions", "≤ ${ltHr + FP_11_MAX_HR_ABOVE_LT}", "${maxRep.second}", Assessment.TOO_HARD,
                    "Max HR reached ${maxRep.second} in ${maxRep.first.stepRef}, ${maxRep.second - ltHr} bpm above LT HR $ltHr.")
            }
        }

        // F-82: spread of repetitions with the same target.
        val paces = done.mapNotNull { r -> byStep[r.stepRef]?.averagePace?.let { r to it } }
        val sameTarget = reps.mapNotNull { it.pace }.distinct().size == 1
        var spread: Int? = null
        if (sameTarget && paces.size >= 2) {
            spread = paces.maxOf { it.second } - paces.minOf { it.second }
            measurements += Measurement("paceSpreadSecPerKm", "$spread")
            if (spread > FP_15_SPREAD) {
                findings += Finding("F-82", "Even repetitions", "≤ $FP_15_SPREAD s/km", "$spread s/km", Assessment.DEVIATION,
                    "The repetitions varied by $spread s/km from the fastest to the slowest.")
            }
        }

        // F-83: pacing pattern.
        val pacing = pacing(paces.map { it.second }, spread)
        measurements += Measurement("pacing", pacing.name)
        when (pacing) {
            Pacing.FAST_START -> findings += Finding("F-83", "Pacing", "even", "fast start", Assessment.DEVIATION,
                "The first repetition was more than $FP_10_PACE_TOLERANCE s/km faster than the others.")
            Pacing.FADED -> findings += Finding("F-83", "Pacing", "even", "faded", Assessment.DEVIATION,
                "The last repetitions were more than $FP_15_SPREAD s/km slower than the first.")
            Pacing.NEGATIVE_SPLIT -> findings += Finding("F-83", "Pacing", "even", "negative split", Assessment.GOOD,
                "The second half of the repetitions was faster within the target – a negative split.")
            Pacing.EVEN -> if (paces.size >= 2) findings += Finding("F-83", "Pacing", "even", "even", Assessment.GOOD, "The repetitions were evenly paced.")
            Pacing.ERRATIC -> Unit
        }

        // F-84: HR recovery in the breaks.
        val recoveries = recoveries(file, reps, byStep, refs, findings, measurements)

        // F-88: stimulus achieved.
        val plannedWork = reps.sumOf { it.durationSec ?: (byStep[it.ref]?.duration ?: 0) }
        val onTarget = results.filter { it.assessment == RepetitionAssessment.ON_TARGET }.sumOf { r -> byStep[r.stepRef]?.duration ?: 0 }
        val share = if (plannedWork > 0) onTarget.toDouble() / plannedWork else 0.0
        measurements += Measurement("workTimeOnTargetPct", "${(share * 1000).roundToInt() / 10.0}")
        val stimulus = when {
            share >= FP_18_STIMULUS_YES -> StimulusAchieved.YES
            share >= FP_19_STIMULUS_PARTLY -> StimulusAchieved.PARTLY
            else -> StimulusAchieved.NO
        }
        measurements += Measurement("stimulusAchieved", stimulus.name)
        findings += Finding("F-88", "Stimulus achieved", "≥ ${(FP_18_STIMULUS_YES * 100).toInt()} % of the work time on target",
            "${(share * 100).roundToInt()} %", if (stimulus == StimulusAchieved.YES) Assessment.GOOD else Assessment.INFO,
            when (stimulus) {
                StimulusAchieved.YES -> "The workout gave the stimulus it was planned for: ${(share * 100).roundToInt()} % of the work time was on target."
                StimulusAchieved.PARTLY -> "The workout partly gave its stimulus: ${(share * 100).roundToInt()} % of the work time was on target."
                StimulusAchieved.NO -> "The workout did not give its planned stimulus: only ${(share * 100).roundToInt()} % of the work time was on target."
            })
        return QualityAssessment(stimulus, pacing, results, recoveries)
    }

    private fun pacing(paces: List<Int>, spread: Int?): Pacing {
        if (paces.size < 3) return Pacing.EVEN
        val first = paces.first()
        val others = paces.drop(1).average()
        val firstTwo = paces.take(2).average()
        val lastTwo = paces.takeLast(2).average()
        val half = paces.size / 2
        return when {
            others - first > FP_10_PACE_TOLERANCE -> Pacing.FAST_START
            lastTwo - firstTwo > FP_15_SPREAD -> Pacing.FADED
            paces.drop(half).average() < paces.take(half).average() - 1 && (spread ?: 0) <= FP_15_SPREAD * 2 -> Pacing.NEGATIVE_SPLIT
            (spread ?: 0) > FP_15_SPREAD * 2 -> Pacing.ERRATIC
            else -> Pacing.EVEN
        }
    }

    private fun recoveries(
        file: FileCompletedActivity,
        reps: List<PlannedStepRef>,
        byStep: Map<String, CompletedPeriod>,
        refs: Map<CompletedPeriod, String>,
        findings: MutableList<Finding>,
        measurements: MutableList<Measurement>,
    ): RecoveryAssessment {
        if (file.samples.none { it.hr != null }) return RecoveryAssessment.NOT_ASSESSED
        val drops = reps.mapNotNull { rep ->
            val work = byStep[rep.ref] ?: return@mapNotNull null
            val index = file.periods.indexOf(work)
            val recovery = file.periods.getOrNull(index + 1)?.takeIf { it.kind == StepKind.RECOVERY || it.kind == StepKind.REST } ?: return@mapNotNull null
            val end = hrAt(file, work.startOffset + work.duration) ?: return@mapNotNull null
            val after = hrAt(file, recovery.startOffset + recovery.duration) ?: return@mapNotNull null
            val drop = end - after
            measurements += Measurement("${refs.getValue(recovery)}.hrDropBpm", "$drop")
            refs.getValue(recovery) to drop
        }
        if (drops.isEmpty()) return RecoveryAssessment.NOT_ASSESSED
        val short = drops.filter { it.second < FP_16_HR_DROP }
        if (short.isNotEmpty()) {
            findings += Finding("F-84", "HR recovery in the breaks", "≥ $FP_16_HR_DROP bpm", short.joinToString(", ") { "${it.first} ${it.second} bpm" },
                Assessment.DEVIATION, "HR dropped less than $FP_16_HR_DROP bpm in ${short.size} of ${drops.size} breaks – the breaks were too short or too fast.")
        } else {
            findings += Finding("F-84", "HR recovery in the breaks", "≥ $FP_16_HR_DROP bpm", "${drops.minOf { it.second }}–${drops.maxOf { it.second }} bpm",
                Assessment.GOOD, "HR dropped at least $FP_16_HR_DROP bpm in every break.")
        }
        if (drops.size >= 3 && drops.zipWithNext().all { (a, b) -> b.second < a.second }) {
            findings += Finding("F-84", "HR recovery in the breaks", null, drops.joinToString(" → ") { "${it.second}" }, Assessment.INFO,
                "The drop in HR shrank break by break – fatigue was building.")
        }
        return if (short.isEmpty()) RecoveryAssessment.ENOUGH else RecoveryAssessment.TOO_SHORT
    }

    /** F-85: HR drift from the first to the second half at the same pace. */
    private fun drift(type: WorkoutType, file: FileCompletedActivity, findings: MutableList<Finding>, measurements: MutableList<Measurement>) {
        val work = file.periods.filter { it.kind == null || it.kind == StepKind.RUN }
        val from = work.minOfOrNull { it.startOffset } ?: return
        val to = work.maxOfOrNull { it.startOffset + it.duration } ?: return
        val samples = file.samples.filter { it.offset in from until to && it.hr != null && it.pace != null }
        if (samples.size < 12) return
        val (first, second) = samples.take(samples.size / 2) to samples.drop(samples.size / 2)
        val pace1 = first.mapNotNull { it.pace }.average()
        val pace2 = second.mapNotNull { it.pace }.average()
        if (abs(pace1 - pace2) > FP_31_COMPARABLE_PACE) return
        val hr1 = first.mapNotNull { it.hr }.average()
        val hr2 = second.mapNotNull { it.hr }.average()
        val driftPct = (hr2 - hr1) / hr1
        measurements += Measurement("hrDriftPct", "${(driftPct * 1000).roundToInt() / 10.0}")
        if (driftPct > FP_17_HR_DRIFT) {
            findings += Finding("F-85", "HR drift", "≤ ${(FP_17_HR_DRIFT * 100).toInt()} %", "${(driftPct * 1000).roundToInt() / 10.0} %",
                if (type == WorkoutType.TEMPO) Assessment.DEVIATION else Assessment.INFO,
                "HR rose ${(driftPct * 1000).roundToInt() / 10.0} % from the first to the second half at the same pace.")
        }
    }

    /** F-87: the first part of a race against the average pace. */
    private fun racePacing(file: FileCompletedActivity, findings: MutableList<Finding>, measurements: MutableList<Measurement>) {
        val first = file.periods.firstOrNull()?.averagePace ?: return
        val average = file.averagePace ?: return
        measurements += Measurement("race.firstPartPaceDeltaSecPerKm", "${first - average}")
        if (average - first > FP_10_PACE_TOLERANCE) {
            findings += Finding("F-87", "Race pacing", "even", "fast start", Assessment.INFO,
                "The first part was ${average - first} s/km faster than the average pace.")
        }
    }

    /** F-90 – F-95: running form. */
    private fun runningForm(
        type: WorkoutType,
        file: FileCompletedActivity,
        baseline: List<FileCompletedActivity>,
        findings: MutableList<Finding>,
        measurements: MutableList<Measurement>,
    ) {
        // F-90: form drift from the first to the last third (or the first to the last work periods).
        val parts = if (type in QUALITY) file.periods.filter { it.kind == StepKind.RUN } else file.periods.filter { it.kind == null }.ifEmpty { file.periods }
        var formFaded = false
        if (parts.size >= 2) {
            val first = parts.first()
            val last = parts.last()
            val comparable = first.averagePace != null && last.averagePace != null && abs(first.averagePace - last.averagePace) <= FP_31_COMPARABLE_PACE
            if (comparable && flat(first) && flat(last)) {
                val cadenceDrop = if (first.cadence != null && last.cadence != null) first.cadence - last.cadence else null
                val contactRise = if (first.groundContactTime != null && last.groundContactTime != null) last.groundContactTime - first.groundContactTime else null
                cadenceDrop?.let { measurements += Measurement("form.cadenceDropSpm", "$it") }
                contactRise?.let { measurements += Measurement("form.groundContactRiseMs", "$it") }
                if ((cadenceDrop ?: 0) > FP_33_CADENCE_DROP || (contactRise ?: 0) > FP_34_CONTACT_RISE) {
                    formFaded = true
                    findings += Finding("F-90", "Running form", "stable", listOfNotNull(cadenceDrop?.let { "cadence −$it spm" }, contactRise?.let { "contact +$it ms" }).joinToString(", "),
                        Assessment.INFO, "The running form faded at the end: " +
                            listOfNotNull(cadenceDrop?.takeIf { it > 0 }?.let { "the cadence fell $it steps per minute" }, contactRise?.takeIf { it > 0 }?.let { "the ground contact time rose $it ms" }).joinToString(" and ") +
                            " at the same pace.")
                }
            }
        }
        val current = averages(file)

        // F-91, F-93, F-94: against the baseline of easy runs at a comparable pace.
        val comparable = baseline.filter { it.hasRunningDynamics() && it.averagePace != null && file.averagePace != null && abs(it.averagePace - file.averagePace) <= FP_31_COMPARABLE_PACE }
            .take(FP_35_BASELINE_RUNS).map(::averages)
        if (comparable.size >= 2) {
            val base = Averages(
                cadence = median(comparable.mapNotNull { it.cadence }),
                stride = median(comparable.mapNotNull { it.stride }),
                contact = median(comparable.mapNotNull { it.contact }),
                verticalRatio = median(comparable.mapNotNull { it.verticalRatio }),
                balance = null,
            )
            base.cadence?.let { measurements += Measurement("baseline.cadenceSpm", "${it.roundToInt()}") }
            base.contact?.let { measurements += Measurement("baseline.groundContactMs", "${it.roundToInt()}") }
            current.cadence?.let { measurements += Measurement("run.cadenceSpm", "${it.roundToInt()}") }
            current.contact?.let { measurements += Measurement("run.groundContactMs", "${it.roundToInt()}") }
            val worseCadence = current.cadence != null && base.cadence != null && current.cadence < base.cadence * (1 - FP_36_BASELINE_DEVIATION)
            val worseContact = current.contact != null && base.contact != null && current.contact > base.contact * (1 + FP_36_BASELINE_DEVIATION)
            val betterBoth = current.cadence != null && base.cadence != null && current.contact != null && base.contact != null &&
                current.cadence > base.cadence && current.contact < base.contact * (1 - FP_36_BASELINE_DEVIATION)
            when {
                worseCadence || worseContact -> findings += Finding("F-91", "Running form against the baseline", "baseline", "worse", Assessment.INFO,
                    "The running form was below your baseline from easy runs at the same pace (${listOfNotNull(
                        current.cadence?.let { c -> base.cadence?.let { "cadence ${c.roundToInt()} against ${it.roundToInt()} spm" } },
                        current.contact?.let { c -> base.contact?.let { "ground contact ${c.roundToInt()} against ${it.roundToInt()} ms" } },
                    ).joinToString(", ")}).")
                betterBoth -> findings += Finding("F-91", "Running form against the baseline", "baseline", "better", Assessment.GOOD,
                    "Shorter ground contact and a higher cadence than your baseline at the same pace – better running economy.")
            }
            if (current.stride != null && base.stride != null && current.cadence != null && base.cadence != null &&
                current.stride > base.stride * (1 + FP_36_BASELINE_DEVIATION) && current.cadence < base.cadence
            ) {
                findings += Finding("F-93", "Overstriding", "baseline", "longer stride, lower cadence", Assessment.INFO,
                    "A longer stride with a lower cadence than your baseline – you probably landed in front of the body.")
            }
            if (current.verticalRatio != null && base.verticalRatio != null && current.verticalRatio > base.verticalRatio * (1 + FP_36_BASELINE_DEVIATION)) {
                findings += Finding("F-94", "Vertical ratio", "baseline", "higher", Assessment.INFO,
                    "The vertical ratio was above your baseline – energy went up instead of forward.")
            }
        }

        // F-92: balance.
        current.balance?.let { balance ->
            measurements += Measurement("run.groundContactBalancePct", "${(balance * 10).roundToInt() / 10.0}")
            if (outside(balance)) {
                val inARow = 1 + baseline.take(FP_38_IMBALANCED_RUNS - 1).count { b -> averages(b).balance?.let(::outside) == true }
                findings += if (inARow >= FP_38_IMBALANCED_RUNS) {
                    Finding("F-92", "Ground contact balance", "50 % ± $FP_37_BALANCE", "${(balance * 10).roundToInt() / 10.0} %", Assessment.DEVIATION,
                        "The ground contact balance has been uneven on $inARow runs in a row. If it persists, have it checked – it can be an early sign of an injury or of compensating.")
                } else {
                    Finding("F-92", "Ground contact balance", "50 % ± $FP_37_BALANCE", "${(balance * 10).roundToInt() / 10.0} %", Assessment.INFO,
                        "The ground contact balance was uneven (${(balance * 10).roundToInt() / 10.0} % left).")
                }
            }
        }

        // F-95: stable form with HR drift.
        if (!formFaded && findings.any { it.rule == "F-85" }) {
            findings += Finding("F-95", "Running form with HR drift", null, "stable form", Assessment.INFO,
                "Your running form stayed stable while HR drifted – the cause is the condition of the day or the weather, not the running form.")
        }
    }

    private data class Averages(val cadence: Double?, val stride: Double?, val contact: Double?, val verticalRatio: Double?, val balance: Double?)

    private fun averages(file: FileCompletedActivity): Averages {
        val periods = file.periods.filter { it.kind == null || it.kind == StepKind.RUN }.ifEmpty { file.periods }
        fun avg(value: (CompletedPeriod) -> Double?): Double? {
            val weighted = periods.mapNotNull { p -> value(p)?.let { it to p.duration } }
            val total = weighted.sumOf { it.second }
            return if (total == 0) null else weighted.sumOf { it.first * it.second } / total
        }
        return Averages(
            cadence = avg { it.cadence?.toDouble() },
            stride = avg { it.strideLength?.toDouble() },
            contact = avg { it.groundContactTime?.toDouble() },
            verticalRatio = avg { it.verticalRatio?.toDouble() },
            balance = avg { it.groundContactBalance?.toDouble() },
        )
    }

    private fun outside(balance: Double) = abs(balance - 50.0) > FP_37_BALANCE.toDouble()

    private fun flat(period: CompletedPeriod): Boolean {
        if (period.distance <= 0) return false
        val climb = (period.elevationGain ?: 0) + (period.elevationLoss ?: 0)
        return climb.toDouble() / period.distance <= FP_32_FLAT * 2
    }

    private fun hrAt(file: FileCompletedActivity, offset: Int): Int? =
        file.samples.filter { it.hr != null }.minByOrNull { abs(it.offset - offset) }?.takeIf { abs(it.offset - offset) <= 15 }?.hr

    /** The pace against the target range: negative is faster than the fast end, positive slower than the slow end. */
    private fun paceDelta(pace: Int?, target: IntRange?): Int? = when {
        pace == null || target == null -> null
        pace < target.first -> pace - target.first
        pace > target.last -> pace - target.last
        else -> 0
    }

    private fun median(values: List<Double>): Double? = values.sorted().let { if (it.isEmpty()) null else if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

    private fun signed(value: Int?): String = when {
        value == null -> "?"
        value > 0 -> "+$value"
        else -> "$value"
    }
}
