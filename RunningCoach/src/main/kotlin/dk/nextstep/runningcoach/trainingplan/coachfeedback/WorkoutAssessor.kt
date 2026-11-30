package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Step
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedInterval
import dk.nextstep.runningcoach.trainingplan.completeworkout.GarminCompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.FileCompletedActivity
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedSteps
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What CMD-01 "Assess workout" assesses: the planned [workout], its Completed activity from an activity file ([file]), from
 * Garmin ([garmin]) or entered by the athlete ([entered]), the athlete's [zones], whether View athlete statistics shows the
 * overload warning, the same definition and variant run earlier ([previous]), and the athlete's earlier easy runs and long
 * runs from activity files, newest first, for the running form baseline ([baseline], F-91).
 */
data class AssessmentInput(
    val workout: Workout,
    val garmin: GarminCompletedActivity?,
    val entered: CompletedActivity?,
    val zones: AthleteZonesCalculated?,
    val overloadWarning: Boolean,
    val previous: GarminCompletedActivity?,
    val file: FileCompletedActivity? = null,
    val baseline: List<FileCompletedActivity> = emptyList(),
)

/**
 * The assessment of CMD-01, before it is recorded as EVT-03: the proposed [verdict], the findings, what was not assessed,
 * the data basis, the [measurements] and, for a quality workout from an activity file, the [quality] assessment.
 */
data class WorkoutAssessment(
    val verdict: Verdict,
    val findings: List<Finding>,
    val notAssessed: List<String>,
    val dataBasis: DataBasis,
    val measurements: List<Measurement> = emptyList(),
    val quality: QualityAssessment? = null,
)

/** CMD-01 "Assess workout" by TrainingParadigme/Feedback-rules.md. The rule IDs (F-xx, FP-xx) refer to that file. */
object WorkoutAssessor {

    // Parameters (Feedback-rules.md, initial values).
    private const val FP_01_WORK_SHARE = 0.90
    private const val FP_02_TOTAL_SHARE = 0.80
    private const val FP_10_PACE_TOLERANCE = 5
    private const val FP_11_MAX_HR_ABOVE_LT = 5
    private const val FP_12_HR_GAP = 8
    private val FP_13_ANAEROBIC_QUALITY = BigDecimal("2.0")
    private val FP_14_ANAEROBIC_EASY = BigDecimal("1.0")
    private const val FP_21_EFFORT_ABOVE = 2
    private const val FP_22_COMPLIANCE = 70
    private const val FP_23_STOPS = 0.05
    private const val FP_24_LT_PACE = 5

    /** FP-20: expected Effort (RPE) per workout type. */
    private val FP_20_EFFORT = mapOf(
        WorkoutType.RECOVERY to 1..2,
        WorkoutType.EASY to 2..4,
        WorkoutType.LONG_RUN to 3..5,
        WorkoutType.TEMPO to 5..6,
        WorkoutType.THRESHOLD to 6..7,
        WorkoutType.SPEED to 7..9,
        WorkoutType.TEST_RACE to 9..10,
        WorkoutType.RACE to 9..10,
    )

    private val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO)
    private val RACES = setOf(WorkoutType.TEST_RACE, WorkoutType.RACE)

    fun assess(input: AssessmentInput): WorkoutAssessment {
        val w = input.workout
        // F-05: an activity file is assessed by sections 3 and 4 from its summary, and by sections 3a and 5 from its periods.
        val g = input.file?.summary() ?: input.garmin
        val dataBasis = when {
            input.file != null -> DataBasis.ACTIVITY_FILE
            g != null -> DataBasis.GARMIN_SUMMARY
            else -> DataBasis.ENTERED
        }
        val findings = mutableListOf<Finding>()
        val notAssessed = input.file?.let { notAssessed(it) } ?: notAssessed(w, g)
        val active = g?.intervals?.filter { it.kind == StepKind.RUN }.orEmpty()
        val activeHr = active.weightedAverage { it.averageHr } ?: g?.averageHr
        val activeMax = active.mapNotNull { it.maxHr }.maxOrNull() ?: g?.maxHr
        val activePace = active.weightedAverage { it.averagePace } ?: g?.averagePace ?: input.entered?.let(::pace)
        val ltHr = input.zones?.ltHr
        fun zone(name: ZoneName) = input.zones?.zones?.firstOrNull { it.zone == name }

        // F-11 / F-20 / F-32: Incomplete.
        val plannedActive = plannedActiveIntervals(w)
        val workSeconds = plannedWorkSeconds(w)
        var incomplete = false
        if (g != null && active.isNotEmpty() && plannedActive > 1 && active.sumOf { it.count ?: 1 } < plannedActive) {
            incomplete = true
            findings += Finding("F-11", "Active intervals", "$plannedActive", "${active.sumOf { it.count ?: 1 }}", Assessment.DEVIATION,
                "${active.sumOf { it.count ?: 1 }} of $plannedActive repetitions were run.")
        } else if (g != null && active.isNotEmpty() && plannedActive > 1) {
            findings += Finding("F-20", "Active intervals", "$plannedActive", "${active.sumOf { it.count ?: 1 }}", Assessment.GOOD,
                "All $plannedActive repetitions were run.")
        }
        val activeSeconds = active.sumOf { it.duration ?: 0L }
        if (workSeconds != null && activeSeconds > 0 && activeSeconds < workSeconds * FP_01_WORK_SHARE) {
            incomplete = true
            findings += Finding("F-11", "Work time", time(workSeconds), time(activeSeconds), Assessment.DEVIATION,
                "The repetitions lasted ${time(activeSeconds)} against ${time(workSeconds)} planned.")
        }
        val duration = g?.duration ?: input.entered?.duration
        val distance = g?.distance ?: input.entered?.distance
        w.totalTime?.let { planned ->
            if (duration != null && duration < planned * 60 * FP_02_TOTAL_SHARE) {
                incomplete = true
                findings += Finding("F-11", "Total time", "$planned min", time(duration), Assessment.DEVIATION,
                    "The workout lasted ${time(duration)} against $planned min planned.")
            }
        }
        w.distance?.let { planned ->
            if (distance != null && w.type !in RACES && distance < planned.multiply(BigDecimal(FP_02_TOTAL_SHARE))) {
                incomplete = true
                findings += Finding("F-11", "Distance", "${km(planned)} km", "${km(distance)} km", Assessment.DEVIATION,
                    "${km(distance)} km against ${km(planned)} km planned.")
            }
        }

        when (w.type) {
            in QUALITY -> quality(w, g, active, activePace, activeHr, activeMax, ltHr, zone(ZoneName.RECOVERY)?.hr?.to, findings)
            WorkoutType.EASY, WorkoutType.LONG_RUN -> easy(g, activePace, zone(ZoneName.EASY_LONG), zone(ZoneName.LT1_CEILING)?.hr?.to, findings)
            WorkoutType.RECOVERY -> zone(ZoneName.RECOVERY)?.hr?.to?.let { limit ->
                g?.averageHr?.let { hr ->
                    findings += if (hr > limit) {
                        Finding("F-40", "Average HR", "≤ $limit", "$hr", Assessment.TOO_HARD, "Average HR $hr was above the recovery zone (≤ $limit).")
                    } else {
                        Finding("F-40", "Average HR", "≤ $limit", "$hr", Assessment.GOOD, "Average HR $hr stayed in the recovery zone.")
                    }
                }
            }
            else -> race(w, g, input.entered, ltHr, findings)
        }

        every(input, activePace, activeHr, findings)

        var periods: PeriodAssessment? = null
        if (input.file != null) {
            // F-21 and F-24 are replaced by F-80 – F-83 when the periods are known.
            findings.removeAll { it.rule == "F-21" || it.rule == "F-24" || it.rule == "F-04" }
            periods = PeriodAssessor.assess(w.type, PlannedSteps.flatten(w), input.file, ltHr, input.baseline)
            findings += periods.findings
        }

        val verdict = when {
            incomplete -> Verdict.INCOMPLETE
            findings.any { it.assessment == Assessment.TOO_HARD } -> Verdict.TOO_HARD
            findings.any { it.assessment == Assessment.TOO_EASY } -> Verdict.TOO_EASY
            else -> Verdict.AS_PLANNED
        }
        return WorkoutAssessment(verdict, findings, notAssessed, dataBasis, periods?.measurements.orEmpty(), periods?.quality)
    }

    /** F-03: what an activity file cannot show. */
    private fun notAssessed(file: FileCompletedActivity): List<String> = buildList {
        if (file.averageHr == null && file.periods.none { it.averageHr != null }) add("HR")
        if (!file.hasRunningDynamics()) add("running form")
    }

    /** F-20 – F-27: quality workouts. */
    private fun quality(
        w: Workout,
        g: GarminCompletedActivity?,
        active: List<CompletedInterval>,
        activePace: Int?,
        activeHr: Int?,
        activeMax: Int?,
        ltHr: Int?,
        recoveryLimit: Int?,
        findings: MutableList<Finding>,
    ) {
        // F-21 (F-04): only when all repetitions have the same target pace.
        targetPace(w)?.let { (fastest, slowest) ->
            activePace?.let { pace ->
                val target = paceText(fastest, slowest)
                findings += when {
                    pace < fastest - FP_10_PACE_TOLERANCE -> Finding("F-21", "Pace of the repetitions", target, pace(pace), Assessment.TOO_HARD,
                        "The repetitions averaged ${pace(pace)}/km, ${fastest - pace} s/km faster than the target $target.")
                    pace > slowest + FP_10_PACE_TOLERANCE -> Finding("F-21", "Pace of the repetitions", target, pace(pace), Assessment.TOO_EASY,
                        "The repetitions averaged ${pace(pace)}/km, ${pace - slowest} s/km slower than the target $target.")
                    else -> Finding("F-21", "Pace of the repetitions", target, pace(pace), Assessment.GOOD,
                        "The repetitions averaged ${pace(pace)}/km against the target $target.")
                }
            }
        } ?: activePace?.let {
            findings += Finding("F-04", "Pace of the repetitions", null, pace(it), Assessment.INFO,
                "The repetitions averaged ${pace(it)}/km; with mixed target paces the pace is not assessed against a target.")
        }
        if (g == null || ltHr == null || w.type == WorkoutType.SPEED) return
        // F-22: Threshold at or just below LT HR; Tempo (and 20 × 400 m) always below.
        activeHr?.let { hr ->
            val below = w.type == WorkoutType.TEMPO || w.definition == "Training-20x400.md"
            val tooHard = if (below) hr >= ltHr else hr > ltHr
            findings += if (tooHard) {
                Finding("F-22", "HR of the repetitions", if (below) "< $ltHr" else "≤ $ltHr", "$hr", Assessment.TOO_HARD,
                    "Average HR of the repetitions was $hr against LT HR $ltHr – ${if (below) "it should stay below" else "at or just below"} LT HR.")
            } else {
                Finding("F-22", "HR of the repetitions", if (below) "< $ltHr" else "≤ $ltHr", "$hr", Assessment.GOOD,
                    "Average HR of the repetitions was $hr, ${if (below) "below" else "at or just below"} LT HR $ltHr.")
            }
        }
        // F-23 and F-24.
        activeMax?.let { max ->
            if (max > ltHr + FP_11_MAX_HR_ABOVE_LT) {
                findings += Finding("F-23", "Max HR of the repetitions", "≤ ${ltHr + FP_11_MAX_HR_ABOVE_LT}", "$max", Assessment.TOO_HARD,
                    "Max HR reached $max, ${max - ltHr} bpm above LT HR – the last repetitions were too hard.")
            }
            activeHr?.let { if (max - it > FP_12_HR_GAP) findings += Finding("F-24", "HR through the workout", null, "$it–$max", Assessment.INFO,
                "Average HR $it and max HR $max: HR probably rose through the workout. It can only be confirmed per repetition.") }
        }
        // F-25: the breaks.
        val breaks = g.intervals.filter { it.kind == StepKind.RECOVERY || it.kind == StepKind.REST }
        breaks.weightedAverage { it.averageHr }?.let { hr ->
            if (recoveryLimit != null && hr > recoveryLimit) {
                findings += Finding("F-25", "HR in the breaks", "≤ $recoveryLimit", "$hr", Assessment.DEVIATION,
                    "Average HR in the breaks was $hr, above the recovery zone (≤ $recoveryLimit) – easier breaks give better repetitions.")
            }
        }
        // F-26: warm-up and cool-down.
        if (g.intervals.isNotEmpty()) {
            val planned = w.steps.map { it.kind }
            if (StepKind.WARM_UP in planned && g.intervals.none { it.kind == StepKind.WARM_UP }) {
                findings += Finding("F-26", "Warm-up", "Yes", "No", Assessment.DEVIATION, "The warm-up is missing.")
            }
            if (StepKind.COOL_DOWN in planned && g.intervals.none { it.kind == StepKind.COOL_DOWN }) {
                findings += Finding("F-26", "Cool-down", "Yes", "No", Assessment.DEVIATION, "The cool-down is missing.")
            }
        }
        // F-27.
        g.anaerobicEffect?.let {
            if (it >= FP_13_ANAEROBIC_QUALITY) {
                findings += Finding("F-27", "Anaerobic training effect", "< $FP_13_ANAEROBIC_QUALITY", "$it", Assessment.TOO_HARD,
                    "The anaerobic training effect was $it – a ${w.type.name.lowercase()} workout should be aerobic.")
            }
        }
    }

    /** F-30 – F-34: easy runs and long runs. */
    private fun easy(
        g: GarminCompletedActivity?,
        pace: Int?,
        easyZone: dk.nextstep.runningcoach.athleteprofile.managerunningprofile.Zone?,
        lt1Ceiling: Int?,
        findings: MutableList<Finding>,
    ) {
        g?.averageHr?.let { hr ->
            if (lt1Ceiling != null) {
                findings += if (hr > lt1Ceiling) {
                    Finding("F-30", "Average HR", "≤ $lt1Ceiling", "$hr", Assessment.TOO_HARD,
                        "Average HR $hr was above the LT1 ceiling ($lt1Ceiling) – the grey zone. Easy runs stay below LT1.")
                } else {
                    Finding("F-30", "Average HR", "≤ $lt1Ceiling", "$hr", Assessment.GOOD, "Average HR $hr stayed below the LT1 ceiling.")
                }
            }
        }
        val fastest = easyZone?.pace?.fastest
        if (pace != null && fastest != null && pace < fastest) {
            findings += Finding("F-31", "Pace", "${pace(fastest)} or slower", pace(pace), Assessment.DEVIATION,
                "The pace ${pace(pace)}/km was faster than the easy pace (${pace(fastest)}/km or slower).")
        }
        g?.anaerobicEffect?.let {
            if (it > FP_14_ANAEROBIC_EASY) {
                findings += Finding("F-33", "Anaerobic training effect", "≤ $FP_14_ANAEROBIC_EASY", "$it", Assessment.TOO_HARD,
                    "The anaerobic training effect was $it – an easy run should be close to 0.")
            }
        }
        val easyTop = easyZone?.hr?.to
        g?.maxHr?.let { max ->
            if (easyTop != null && max > easyTop + 15) {
                findings += Finding("F-34", "Max HR", null, "$max", Assessment.INFO, "Max HR reached $max, e.g. on hills.")
            }
        }
    }

    /** F-45 – F-47: test races and races. */
    private fun race(w: Workout, g: GarminCompletedActivity?, entered: CompletedActivity?, ltHr: Int?, findings: MutableList<Finding>) {
        val predicted = w.targetTime?.let(::seconds)
        val result = g?.duration ?: entered?.duration
        if (predicted != null && result != null) {
            val diff = result - predicted
            findings += Finding("F-45", "Result", time(predicted), time(result), if (diff <= 0) Assessment.GOOD else Assessment.INFO,
                if (diff <= 0) "The time ${time(result)} was ${time(-diff)} faster than the predicted ${time(predicted)}."
                else "The time ${time(result)} was ${time(diff)} slower than the predicted ${time(predicted)}.")
        }
        if (g?.averageHr != null && ltHr != null) {
            findings += Finding("F-46", "Average HR", "LT HR $ltHr", "${g.averageHr}", Assessment.INFO,
                "Average HR was ${g.averageHr} against LT HR $ltHr.")
        }
        findings += Finding("F-47", "LT", null, null, Assessment.INFO,
            "Record the race result under Goals: Approve LT after race proposes new LT values from it.")
    }

    /** F-50 – F-56: every workout. */
    private fun every(input: AssessmentInput, activePace: Int?, activeHr: Int?, findings: MutableList<Finding>) {
        val g = input.garmin
        val w = input.workout
        val effort = g?.effort ?: input.entered?.effort
        val feel = g?.feel ?: input.entered?.feel
        val expected = FP_20_EFFORT.getValue(w.type)
        effort?.let {
            val range = "${expected.first}–${expected.last}"
            findings += when {
                it >= expected.last + FP_21_EFFORT_ABOVE && findings.none { f -> f.assessment == Assessment.TOO_HARD } ->
                    Finding("F-50", "Effort", range, "$it", Assessment.DEVIATION,
                        "Effort $it was well above the expected $range for this workout at the right intensity – an early sign of fatigue.")
                it in expected -> Finding("F-50", "Effort", range, "$it", Assessment.GOOD, "Effort $it matched the expected $range.")
                else -> Finding("F-50", "Effort", range, "$it", Assessment.INFO, "Effort was $it against the expected $range.")
            }
        }
        feel?.let { if (it <= 25) findings += Finding("F-51", "Feel", null, feelText(it), Assessment.INFO, "You felt ${feelText(it).lowercase()} during the run.") }
        g?.compliance?.let {
            findings += if (it < FP_22_COMPLIANCE) {
                Finding("F-52", "Compliance", "≥ $FP_22_COMPLIANCE %", "$it %", Assessment.DEVIATION, "Garmin rated the workout as $it % followed.")
            } else {
                Finding("F-52", "Compliance", "≥ $FP_22_COMPLIANCE %", "$it %", Assessment.GOOD, "Garmin rated the workout as $it % followed.")
            }
        }
        val duration = g?.duration
        val moving = g?.movingTime
        if (duration != null && moving != null && duration > 0 && moving < duration * (1 - FP_23_STOPS)) {
            findings += Finding("F-53", "Stops", null, time(duration - moving), Assessment.INFO, "The workout had ${time(duration - moving)} of stops.")
        }
        if (input.overloadWarning) {
            findings += Finding("F-54", "Training load", null, null, Assessment.INFO,
                "Statistics shows early signs of overload: cut recovery runs first, then Sunday volume; quality workouts are protected.")
        }
        val previous = input.previous
        if (previous != null && activePace != null && activeHr != null) {
            val prevActive = previous.intervals.filter { it.kind == StepKind.RUN }
            val prevPace = prevActive.weightedAverage { it.averagePace } ?: previous.averagePace
            val prevHr = prevActive.weightedAverage { it.averageHr } ?: previous.averageHr
            if (prevPace != null && prevHr != null && abs(prevPace - activePace) <= 3) {
                if (activeHr <= prevHr - 3) {
                    findings += Finding("F-55", "Progress", "HR $prevHr", "HR $activeHr", Assessment.GOOD,
                        "The same pace as last time at a ${prevHr - activeHr} bpm lower HR – progress.")
                } else if (activeHr >= prevHr + 3) {
                    findings += Finding("F-55", "Progress", "HR $prevHr", "HR $activeHr", Assessment.DEVIATION,
                        "The same pace as last time at a ${activeHr - prevHr} bpm higher HR – a sign of fatigue.")
                }
            }
        }
        val garminLt = g?.ltPace
        val ltPace = input.zones?.ltPace
        if (garminLt != null && ltPace != null && garminLt <= ltPace - FP_24_LT_PACE) {
            findings += Finding("F-56", "Garmin's LT estimate", pace(ltPace), pace(garminLt), Assessment.INFO,
                "Garmin estimates LT pace at ${pace(garminLt)}/km, faster than your ${pace(ltPace)}/km. A test race shows whether LT can be updated.")
        }
    }

    /** F-03: what the data basis cannot show. */
    private fun notAssessed(w: Workout, g: GarminCompletedActivity?): List<String> = buildList {
        if (g == null) {
            add("HR")
        }
        if (w.type in QUALITY) {
            add("each repetition")
            add("HR recovery in the breaks")
        }
        add("HR drift within a repetition or a run")
        add("time in zones")
        if (w.type in RACES) add("pacing in the race")
    }

    /** Planned repetitions: the Run steps of the main work, not strides (≤ 30 s), counted once per repetition. */
    private fun plannedActiveIntervals(w: Workout): Int = w.steps.sumOf { step ->
        when {
            step.repeat != null -> {
                val runs = step.steps.orEmpty().count { it.kind == StepKind.RUN && !stride(it) }
                runs * step.repeat
            }
            step.kind == StepKind.RUN && !stride(step) -> 1
            else -> 0
        }
    }

    /** Planned work time in seconds, when every Run step of the main work is given as time. */
    private fun plannedWorkSeconds(w: Workout): Long? {
        var total = 0L
        for (step in w.steps) {
            if (step.repeat != null) {
                for (inner in step.steps.orEmpty().filter { it.kind == StepKind.RUN && !stride(it) }) {
                    total += (seconds(inner.duration ?: return null) ?: return null) * step.repeat
                }
            } else if (step.kind == StepKind.RUN && !stride(step)) {
                total += seconds(step.duration ?: return null) ?: return null
            }
        }
        return total.takeIf { it > 0 }
    }

    /** F-04: the target pace when all repetitions have the same one. */
    private fun targetPace(w: Workout): Pair<Int, Int>? {
        val runs = w.steps.flatMap { if (it.repeat != null) it.steps.orEmpty() else listOf(it) }.filter { it.kind == StepKind.RUN && !stride(it) }
        val paces = runs.mapNotNull { it.pace }.distinct()
        if (runs.isEmpty() || paces.size != 1) return null
        val parts = Regex("""(\d{1,2}):(\d{2})""").findAll(paces.single()).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        return when (parts.size) {
            1 -> parts[0] to parts[0]
            2 -> minOf(parts[0], parts[1]) to maxOf(parts[0], parts[1])
            else -> null
        }
    }

    private fun stride(step: Step): Boolean = step.duration?.let(::seconds)?.let { it <= 30 } ?: false

    private fun List<CompletedInterval>.weightedAverage(value: (CompletedInterval) -> Int?): Int? {
        val weighted = mapNotNull { i -> value(i)?.let { it to (i.duration ?: 1L) } }
        val weight = weighted.sumOf { it.second }
        return if (weighted.isEmpty() || weight == 0L) null else (weighted.sumOf { it.first * it.second }.toDouble() / weight).roundToInt()
    }

    private fun pace(entered: CompletedActivity): Int? =
        entered.distance.takeIf { it.signum() > 0 }?.let { (entered.duration / it.toDouble()).roundToInt() }

    /** "15:00", "1:35:00" or "~21:15" in seconds; null for a distance or text. */
    fun seconds(text: String): Long? {
        val parts = text.trim().removePrefix("~").split(":")
        if (parts.size !in 2..3) return null
        return parts.fold(0L) { total, part -> total * 60 + (part.trim().toLongOrNull() ?: return null) }
    }

    fun time(seconds: Long): String {
        val s = maxOf(seconds, 0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun pace(secondsPerKm: Int): String = "%d:%02d".format(secondsPerKm / 60, secondsPerKm % 60)

    private fun paceText(fastest: Int, slowest: Int) = if (fastest == slowest) pace(fastest) else "${pace(fastest)}–${pace(slowest)}"

    private fun km(value: BigDecimal) = value.stripTrailingZeros().toPlainString()

    fun feelText(feel: Int): String = when {
        feel <= 12 -> "Very weak"
        feel <= 37 -> "Weak"
        feel <= 62 -> "Normal"
        feel <= 87 -> "Strong"
        else -> "Very strong"
    }
}
