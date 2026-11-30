package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind

// Bounded context Training Plan, use case "Complete workout":
// ProducktOwner/contexts/training/models/Feature-004-complete-workout.yaml
//
// AGG-05 "Completed activity" › Periods: "The periods of AGG-05 are matched to the planned activity steps in this order: by
// the workout steps in a FIT file when the watch ran the workout as a structured workout; else by the laps when they
// follow the steps (manual or interval laps), by order and duration; else they are found from pace and HR per second, as
// work and recovery periods matched to the steps. A run without repetitions (easy run, long run, recovery run) is split
// into thirds." The periods are what TrainingParadigme/Feedback-rules.md section 3a (per repetition) and section 5
// (running form) assess.

/** A planned activity step flattened: repetitions expanded, so "S2.3" is the 3rd repetition's run step. */
data class PlannedStep(
    val ref: String,
    val kind: StepKind,
    val durationSec: Int?,
    val distanceM: Int?,
    val paceSecPerKm: IntRange?,
)

/** AGG-05 › Periods: a part of the run matched to a planned activity step; [plannedStepRef] is null when none matches. */
data class ActivityPeriod(
    val kind: StepKind?,
    val plannedStepRef: String?,
    val startOffsetSec: Int,
    val durationSec: Int,
    val distanceM: Double,
    val avgPaceSecPerKm: Int?,
    val avgHr: Int?,
    val maxHr: Int?,
    val cadenceSpm: Int?,
    val strideLengthM: Double?,
    val groundContactMs: Double?,
    val groundContactBalancePct: Double?,
    val verticalOscillationCm: Double?,
    val verticalRatioPct: Double?,
    val elevationGainM: Int?,
    val elevationLossM: Int?,
)

/** How the periods were found (Feature-004, AGG-05 rule on periods, in the order they are tried). */
enum class PeriodMatching { WORKOUT_STEPS, LAPS, DETECTED, THIRDS }

object ActivityPeriods {
    /** LAPS: a lap follows its step when its duration is within this share of the planned duration (or distance) … */
    const val LAP_TOLERANCE_SHARE = 0.30

    /** … or within this many seconds of the planned duration. */
    const val LAP_TOLERANCE_SEC = 30

    /** DETECTED: the rolling median of speed covers this many seconds … */
    const val SMOOTHING_WINDOW_SEC = 15

    /** … but at most half the shortest planned step, and never fewer than this many seconds. */
    const val MIN_SMOOTHING_WINDOW_SEC = 3

    /** DETECTED: a work or recovery segment shorter than max(this, share × planned step) is merged into its neighbours. */
    const val MIN_SEGMENT_SEC = 5

    /** DETECTED: the share of the planned repetition (or recovery) below which a segment is too short to count. */
    const val MIN_SEGMENT_SHARE = 0.30

    /**
     * DETECTED without a planned pace: work is faster than the midpoint between these percentiles of the smoothed speed
     * (the recoveries are at the low end, the repetitions at the high end).
     */
    const val FALLBACK_LOW_PERCENTILE = 0.20
    const val FALLBACK_HIGH_PERCENTILE = 0.90

    /** A planned recovery without a pace is assumed to be run at this share of the work speed (a REST step is standing still). */
    const val RECOVERY_SPEED_SHARE = 0.6

    /** Average pace is only given for a period of at least this many metres. */
    const val MIN_PACE_DISTANCE_M = 50.0

    /** A gap between two samples longer than this (a pause) counts as this many seconds in time-weighted averages. */
    const val MAX_SAMPLE_WEIGHT_SEC = 10

    /**
     * The periods of [activity] matched to [steps] (Feature-004, AGG-05 rule on periods). An empty [steps] or a plan without
     * repetitions (no RUN step after a RECOVERY/REST step) gives thirds by time with kind null and no planned step.
     */
    fun match(activity: ParsedActivity, steps: List<PlannedStep>): Pair<PeriodMatching, List<ActivityPeriod>> {
        // A single-step run (easy run, long run, recovery run) is always split into thirds, so the running form can be
        // compared from the first to the last third (Feedback-rules.md, F-90).
        if (steps.size <= 1) return Pair(PeriodMatching.THIRDS, thirds(activity))
        byWorkoutSteps(activity, steps)?.let { return Pair(PeriodMatching.WORKOUT_STEPS, it) }
        byLaps(activity, steps)?.let { return Pair(PeriodMatching.LAPS, it) }
        if (hasRepetitions(steps)) detected(activity, steps)?.let { return Pair(PeriodMatching.DETECTED, it) }
        return Pair(PeriodMatching.THIRDS, thirds(activity))
    }

    /** HR, pace, cadence and altitude every [everySec] seconds for the chart. */
    fun downsample(activity: ParsedActivity, everySec: Int = 10): List<ActivitySample> {
        require(everySec > 0) { "everySec must be positive" }
        return activity.samples.groupBy { it.offsetSec / everySec }.toSortedMap().map { (bucket, samples) ->
            ActivitySample(
                offsetSec = bucket * everySec,
                distanceM = samples.lastOrNull { it.distanceM != null }?.distanceM,
                speedMps = samples.mapNotNull { it.speedMps }.averageOrNull()?.let { round(it, 3) },
                hr = samples.mapNotNull { it.hr }.averageOrNull()?.let { Math.round(it).toInt() },
                cadenceSpm = samples.mapNotNull { it.cadenceSpm }.averageOrNull()?.let { Math.round(it).toInt() },
                altitudeM = samples.mapNotNull { it.altitudeM }.averageOrNull()?.let { round(it, 1) },
                strideLengthM = null,
                groundContactMs = null,
                groundContactBalancePct = null,
                verticalOscillationCm = null,
                verticalRatioPct = null,
            )
        }
    }

    // --- The plan ---------------------------------------------------------------------------------------------------

    private fun hasRepetitions(steps: List<PlannedStep>): Boolean {
        var afterBreak = false
        for (step in steps) {
            if (step.kind == StepKind.RECOVERY || step.kind == StepKind.REST) afterBreak = true
            if (step.kind == StepKind.RUN && afterBreak) return true
        }
        return false
    }

    private fun midPace(step: PlannedStep): Double? = step.paceSecPerKm?.let { (it.first + it.last) / 2.0 }

    /** The planned duration of a step: its time, or its distance at its pace. */
    private fun plannedSec(step: PlannedStep): Int? =
        step.durationSec ?: step.distanceM?.let { distance -> midPace(step)?.let { Math.round(distance / 1000.0 * it).toInt() } }

    // --- 1. Workout steps -------------------------------------------------------------------------------------------

    /**
     * Laps that carry the FIT wkt_step_index: consecutive laps of the same workout step are one step; the steps the watch
     * ran are walked in order against the flattened plan (a repeat runs the same step index again, which is the next
     * repetition in the flattened plan). Laps beyond the plan, or without a step index, match no step.
     */
    private fun byWorkoutSteps(activity: ParsedActivity, steps: List<PlannedStep>): List<ActivityPeriod>? {
        if (activity.laps.none { it.workoutStepIndex != null }) return null
        val groups = ArrayList<MutableList<ActivityLap>>()
        var previous: Int? = null
        for (lap in activity.laps) {
            val index = lap.workoutStepIndex
            if (groups.isEmpty() || index == null || index != previous) groups += mutableListOf(lap) else groups.last() += lap
            previous = index
        }
        var next = 0
        return groups.map { laps ->
            val step = if (laps.first().workoutStepIndex != null) steps.getOrNull(next++) else null
            val start = laps.first().startOffsetSec
            val end = laps.last().let { it.startOffsetSec + it.durationSec }
            period(activity, step, start, end, laps.sumOf { it.distanceM })
        }
    }

    // --- 2. Laps ----------------------------------------------------------------------------------------------------

    /** Manual or interval laps: as many laps as planned steps, each close to its step's duration or distance. */
    private fun byLaps(activity: ParsedActivity, steps: List<PlannedStep>): List<ActivityPeriod>? {
        val laps = activity.laps
        if (laps.size != steps.size) return null
        val follows = laps.zip(steps).all { (lap, step) ->
            when {
                step.durationSec != null -> {
                    val tolerance = maxOf(step.durationSec * LAP_TOLERANCE_SHARE, LAP_TOLERANCE_SEC.toDouble())
                    Math.abs(lap.durationSec - step.durationSec) <= tolerance
                }
                step.distanceM != null -> Math.abs(lap.distanceM - step.distanceM) <= step.distanceM * LAP_TOLERANCE_SHARE
                else -> true // a step until the lap button is pressed
            }
        }
        if (!follows) return null
        return laps.zip(steps).map { (lap, step) ->
            period(activity, step, lap.startOffsetSec, lap.startOffsetSec + lap.durationSec, lap.distanceM)
        }
    }

    // --- 3. Detected ------------------------------------------------------------------------------------------------

    private class Segment(val start: Int, val end: Int) {
        val length get() = end - start
    }

    /**
     * Work and recovery periods found from the speed per second (Feedback-rules.md section 9, open decision 2: the
     * thresholds are the constants above and are tuned on real files). Seconds faster than the midpoint between the
     * planned work speed and the planned recovery speed are work; short segments are merged; the work segments that best
     * match the planned repetitions in time order become the work periods, the time between them recovery, the time before
     * the first the warm-up and the time after the last the cool-down. Null when no work is found.
     */
    private fun detected(activity: ParsedActivity, steps: List<PlannedStep>): List<ActivityPeriod>? {
        val total = totalSec(activity)
        if (total <= 0) return null
        val speed = speedPerSecond(activity, total) ?: return null

        val repIndices = steps.indices.filter { steps[it].kind == StepKind.RUN }
        val reps = repIndices.map { steps[it] }
        val breaks = steps.filter { it.kind == StepKind.RECOVERY || it.kind == StepKind.REST }
        val repSec = reps.mapNotNull { plannedSec(it) }.median()
        val breakSec = breaks.mapNotNull { plannedSec(it) }.median()

        val shortest = (reps + breaks).mapNotNull { plannedSec(it) }.minOrNull()
        val window = if (shortest == null) SMOOTHING_WINDOW_SEC else (shortest / 2).coerceIn(MIN_SMOOTHING_WINDOW_SEC, SMOOTHING_WINDOW_SEC)
        val smoothed = rollingMedian(speed, window)

        val threshold = workThreshold(smoothed, reps, breaks)
        val work = BooleanArray(total) { smoothed[it] > threshold }

        // Merge: a recovery gap shorter than the minimum is bridged, then a work segment shorter than the minimum is dropped.
        val minBreak = maxOf(MIN_SEGMENT_SEC.toDouble(), (breakSec ?: 0.0) * MIN_SEGMENT_SHARE)
        val minWork = maxOf(MIN_SEGMENT_SEC.toDouble(), (repSec ?: 0.0) * MIN_SEGMENT_SHARE)
        var segments = segments(work)
        segments = bridge(segments, minBreak)
        segments = segments.filter { it.length >= minWork }
        if (segments.isEmpty()) return null

        val matched = align(segments, reps.map { plannedSec(it)?.toDouble() ?: repSec ?: it.distanceM?.toDouble() ?: 0.0 })
        if (matched.isEmpty()) return null

        val periods = ArrayList<ActivityPeriod>()
        val warmUp = steps.first().takeIf { it.kind == StepKind.WARM_UP }
        val coolDown = steps.last().takeIf { it.kind == StepKind.COOL_DOWN }
        val first = matched.first().second
        if (first.start > 0) periods += period(activity, warmUp, 0, first.start, null, StepKind.WARM_UP)
        matched.forEachIndexed { i, (rep, segment) ->
            val stepIndex = repIndices[rep]
            periods += period(activity, steps[stepIndex], segment.start, segment.end, null)
            val nextSegment = matched.getOrNull(i + 1)?.second
            if (nextSegment != null && nextSegment.start > segment.end) {
                val after = steps.getOrNull(stepIndex + 1)?.takeIf { it.kind == StepKind.RECOVERY || it.kind == StepKind.REST }
                periods += period(activity, after, segment.end, nextSegment.start, null, after?.kind ?: StepKind.RECOVERY)
            }
        }
        val last = matched.last().second
        if (last.end < total) periods += period(activity, coolDown, last.end, total, null, StepKind.COOL_DOWN)
        return periods
    }

    /** The speed in m/s for every second 0 until [total]: the latest sample's speed, or from distance; null without speed. */
    private fun speedPerSecond(activity: ParsedActivity, total: Int): DoubleArray? {
        val samples = activity.samples
        if (samples.none { it.speedMps != null || it.distanceM != null }) return null
        val speed = DoubleArray(total)
        var j = 0
        var current = 0.0
        for (t in 0 until total) {
            while (j < samples.size && samples[j].offsetSec <= t) {
                val sample = samples[j]
                current = sample.speedMps ?: derivedSpeed(samples, j) ?: current
                j++
            }
            speed[t] = current
        }
        return speed
    }

    private fun derivedSpeed(samples: List<ActivitySample>, j: Int): Double? {
        if (j == 0) return null
        val distance = samples[j].distanceM ?: return null
        val previous = samples[j - 1].distanceM ?: return null
        val seconds = samples[j].offsetSec - samples[j - 1].offsetSec
        return if (seconds > 0) maxOf(0.0, distance - previous) / seconds else null
    }

    private fun rollingMedian(values: DoubleArray, window: Int): DoubleArray {
        val half = window / 2
        return DoubleArray(values.size) { i ->
            val from = maxOf(0, i - half)
            val to = minOf(values.size - 1, i + half)
            values.copyOfRange(from, to + 1).sorted().let { it[it.size / 2] }
        }
    }

    /** The speed between work and recovery: the midpoint between the planned work speed and the planned recovery speed. */
    private fun workThreshold(smoothed: DoubleArray, reps: List<PlannedStep>, breaks: List<PlannedStep>): Double {
        val workSpeed = reps.mapNotNull { midPace(it) }.median()?.let { 1000.0 / it }
        val recoverySpeed = when {
            breaks.any { it.kind == StepKind.RECOVERY && it.paceSecPerKm != null } ->
                breaks.mapNotNull { if (it.kind == StepKind.RECOVERY) midPace(it) else null }.median()!!.let { 1000.0 / it }
            breaks.isNotEmpty() && breaks.all { it.kind == StepKind.REST } -> 0.0
            workSpeed != null -> workSpeed * RECOVERY_SPEED_SHARE
            else -> null
        }
        if (workSpeed != null && recoverySpeed != null) return (workSpeed + recoverySpeed) / 2
        val sorted = smoothed.sorted()
        val low = sorted[((sorted.size - 1) * FALLBACK_LOW_PERCENTILE).toInt()]
        val high = sorted[((sorted.size - 1) * FALLBACK_HIGH_PERCENTILE).toInt()]
        return (low + high) / 2
    }

    private fun segments(work: BooleanArray): List<Segment> {
        val segments = ArrayList<Segment>()
        var start = -1
        for (t in work.indices) {
            if (work[t] && start < 0) start = t
            if (!work[t] && start >= 0) {
                segments += Segment(start, t)
                start = -1
            }
        }
        if (start >= 0) segments += Segment(start, work.size)
        return segments
    }

    /** Joins work segments separated by a gap shorter than [minGap] seconds. */
    private fun bridge(segments: List<Segment>, minGap: Double): List<Segment> {
        val joined = ArrayList<Segment>()
        for (segment in segments) {
            val last = joined.lastOrNull()
            if (last != null && segment.start - last.end < minGap) {
                joined[joined.size - 1] = Segment(last.start, segment.end)
            } else {
                joined += segment
            }
        }
        return joined
    }

    /**
     * Matches work segments to the planned repetitions in time order (both in order, each used at most once): as many
     * matches as possible, and among those the smallest relative difference in duration. Returns (repetition, segment).
     */
    private fun align(segments: List<Segment>, planned: List<Double>): List<Pair<Int, Segment>> {
        val m = segments.size
        val n = planned.size
        if (n == 0) return emptyList()
        // score = matches × big − cost, maximised
        val big = 1_000.0
        val score = Array(m + 1) { DoubleArray(n + 1) }
        for (i in 1..m) for (j in 1..n) {
            val cost = if (planned[j - 1] > 0) Math.abs(segments[i - 1].length - planned[j - 1]) / planned[j - 1] else 0.0
            score[i][j] = maxOf(score[i - 1][j], score[i][j - 1], score[i - 1][j - 1] + big - minOf(cost, big / 2))
        }
        val matched = ArrayList<Pair<Int, Segment>>()
        var i = m
        var j = n
        while (i > 0 && j > 0) {
            when (score[i][j]) {
                score[i - 1][j] -> i--
                score[i][j - 1] -> j--
                else -> {
                    matched += Pair(j - 1, segments[i - 1])
                    i--
                    j--
                }
            }
        }
        return matched.reversed()
    }

    // --- 4. Thirds --------------------------------------------------------------------------------------------------

    private fun thirds(activity: ParsedActivity): List<ActivityPeriod> {
        val total = totalSec(activity)
        val first = total / 3
        val second = total * 2 / 3
        return listOf(0 to first, first to second, second to total).map { (start, end) -> period(activity, null, start, end, null) }
    }

    private fun totalSec(activity: ParsedActivity): Int = maxOf(activity.durationSec, activity.samples.lastOrNull()?.offsetSec ?: 0)

    // --- Aggregation ------------------------------------------------------------------------------------------------

    /**
     * One period from [start] until [end] (seconds from the start): the planned [step]'s kind (or [fallbackKind] when no
     * step matches), the distance ([distanceM] from a lap, else from the samples), and the averages of the samples.
     */
    private fun period(
        activity: ParsedActivity,
        step: PlannedStep?,
        start: Int,
        end: Int,
        distanceM: Double?,
        fallbackKind: StepKind? = null,
    ): ActivityPeriod {
        val duration = maxOf(0, end - start)
        val samples = activity.samples
        val inside = samples.indices.filter { samples[it].offsetSec in start until end }
        // A sample counts for the seconds until the next sample (a pause at most MAX_SAMPLE_WEIGHT_SEC).
        val weights = inside.associateWith { i ->
            val gap = (samples.getOrNull(i + 1)?.offsetSec ?: (samples[i].offsetSec + 1)) - samples[i].offsetSec
            minOf(gap, MAX_SAMPLE_WEIGHT_SEC).coerceAtLeast(0).toDouble()
        }

        fun average(value: (ActivitySample) -> Double?): Double? {
            var sum = 0.0
            var weight = 0.0
            for (i in inside) {
                val v = value(samples[i]) ?: continue
                sum += v * weights.getValue(i)
                weight += weights.getValue(i)
            }
            return if (weight > 0) sum / weight else null
        }

        val distance = distanceM ?: distanceBetween(activity, start, end)
        val elevation = ActivityMath.elevation(inside.mapNotNull { samples[it].altitudeM })
        return ActivityPeriod(
            kind = step?.kind ?: fallbackKind,
            plannedStepRef = step?.ref,
            startOffsetSec = start,
            durationSec = duration,
            distanceM = round(distance, 2),
            avgPaceSecPerKm = if (distance >= MIN_PACE_DISTANCE_M && duration > 0) Math.round(duration / (distance / 1000.0)).toInt() else null,
            avgHr = average { it.hr?.toDouble() }?.let { Math.round(it).toInt() },
            maxHr = inside.mapNotNull { samples[it].hr }.maxOrNull(),
            cadenceSpm = average { it.cadenceSpm?.toDouble() }?.let { Math.round(it).toInt() },
            strideLengthM = average { it.strideLengthM }?.let { round(it, 2) },
            groundContactMs = average { it.groundContactMs }?.let { round(it, 1) },
            groundContactBalancePct = average { it.groundContactBalancePct }?.let { round(it, 2) },
            verticalOscillationCm = average { it.verticalOscillationCm }?.let { round(it, 2) },
            verticalRatioPct = average { it.verticalRatioPct }?.let { round(it, 2) },
            elevationGainM = elevation?.first,
            elevationLossM = elevation?.second,
        )
    }

    /** The distance run between two offsets: from the cumulative distance, else from the speed of the samples. */
    private fun distanceBetween(activity: ParsedActivity, start: Int, end: Int): Double {
        val withDistance = activity.samples.filter { it.distanceM != null }
        if (withDistance.isNotEmpty()) return maxOf(0.0, distanceAt(withDistance, end) - distanceAt(withDistance, start))
        val samples = activity.samples
        var distance = 0.0
        for (i in samples.indices) {
            val from = maxOf(samples[i].offsetSec, start)
            val to = minOf(samples.getOrNull(i + 1)?.offsetSec ?: (samples[i].offsetSec + 1), end)
            if (to > from) distance += (samples[i].speedMps ?: 0.0) * (to - from)
        }
        return distance
    }

    /** The cumulative distance at [offset], interpolated between the samples around it. */
    private fun distanceAt(samples: List<ActivitySample>, offset: Int): Double {
        val after = samples.indexOfFirst { it.offsetSec >= offset }
        if (after == -1) return samples.last().distanceM!!
        if (after == 0) return if (samples[0].offsetSec == offset) samples[0].distanceM!! else 0.0
        val a = samples[after - 1]
        val b = samples[after]
        val share = (offset - a.offsetSec).toDouble() / (b.offsetSec - a.offsetSec)
        return a.distanceM!! + (b.distanceM!! - a.distanceM) * share
    }

    private fun round(value: Double, decimals: Int): Double {
        val factor = Math.pow(10.0, decimals.toDouble())
        return Math.round(value * factor) / factor
    }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    @JvmName("averageOrNullInt")
    private fun List<Int>.averageOrNull(): Double? = if (isEmpty()) null else average()

    @JvmName("medianInt")
    private fun List<Int>.median(): Double? = map { it.toDouble() }.median()

    private fun List<Double>.median(): Double? {
        if (isEmpty()) return null
        val sorted = sorted()
        return if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
    }
}
