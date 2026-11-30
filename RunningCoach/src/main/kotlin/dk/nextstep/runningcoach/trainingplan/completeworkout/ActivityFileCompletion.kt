package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime

// Bounded context Training, use case "Complete workout": ProducktOwner/contexts/training/features/Feature-004-complete-workout.md

/**
 * EVT-06 "Workout completed with activity file": the workout is completed with the run in the activity file the athlete
 * uploaded (CMD-05), and [completedActivity] is AGG-05 "Completed activity". The file itself is not kept.
 */
data class WorkoutCompletedWithActivityFile(
    val trainingPlan: String,
    val workout: String,
    val completedActivity: FileCompletedActivity,
) {
    companion object {
        const val TYPE = "WorkoutCompletedWithActivityFile"
    }
}

/**
 * AGG-05 "Completed activity" from an activity file (FIT or TCX). [start] is local time, [distance] km, [duration] and
 * [movingTime] seconds, [averagePace] seconds per km, [cadence] steps per minute, [effort] RPE 1–10 and [feel] 0–100.
 * [periodMatching] says how the periods were matched to the planned steps (WORKOUT_STEPS, LAPS, DETECTED or THIRDS).
 * GPS positions, names, notes and serial numbers are never stored; [device] is only the product name.
 */
data class FileCompletedActivity(
    val fileType: String,
    val start: LocalDateTime,
    val device: String?,
    val distance: BigDecimal,
    val duration: Long,
    val movingTime: Long?,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
    val cadence: Int?,
    val elevationGain: Int?,
    val elevationLoss: Int?,
    val aerobicEffect: BigDecimal?,
    val anaerobicEffect: BigDecimal?,
    val effort: Int?,
    val feel: Int?,
    val periodMatching: String,
    val periods: List<CompletedPeriod>,
    val samples: List<CompletedSample>,
) {
    /** True when the file has running dynamics (stride length or ground contact time) in at least one period. */
    fun hasRunningDynamics(): Boolean = periods.any { it.strideLength != null || it.groundContactTime != null }

    /**
     * The activity as a summary with intervals summed per kind – the same shape as AGG-03 from Garmin – so the criteria of
     * Feedback-rules.md sections 3 and 4 apply to it unchanged.
     */
    fun summary(): GarminCompletedActivity = GarminCompletedActivity(
        garminActivityId = 0,
        name = null,
        activityType = "running",
        start = start,
        workoutName = null,
        distance = distance,
        duration = duration,
        movingTime = movingTime,
        averagePace = averagePace,
        averageHr = averageHr,
        maxHr = maxHr,
        cadence = cadence,
        trainingLoad = null,
        aerobicEffect = aerobicEffect,
        anaerobicEffect = anaerobicEffect,
        effort = effort,
        feel = feel,
        compliance = null,
        ltHr = null,
        ltPace = null,
        intervals = periods.filter { it.kind != null }.groupBy { it.kind!! }.map { (kind, list) ->
            val seconds = list.sumOf { it.duration.toLong() }
            val metres = list.sumOf { it.distance }
            CompletedInterval(
                kind = kind,
                count = list.size,
                distance = BigDecimal(metres).divide(BigDecimal(1000), 2, RoundingMode.HALF_UP),
                duration = seconds,
                averagePace = if (metres >= 50) (seconds * 1000.0 / metres).toInt() else null,
                averageHr = list.mapNotNull { p -> p.averageHr?.let { it * p.duration } }.sum()
                    .takeIf { list.any { it.averageHr != null } }
                    ?.let { it / list.filter { p -> p.averageHr != null }.sumOf { p -> p.duration }.coerceAtLeast(1) },
                maxHr = list.mapNotNull { it.maxHr }.maxOrNull(),
            )
        },
    )
}

/**
 * AGG-05's Periods: Kind (the planned step's kind, null when the period matches no step), Planned step (its local reference,
 * e.g. "S2.3"), Start offset and Duration in seconds, Distance in metres, Average pace in seconds per km, HR in bpm, Cadence
 * in steps per minute, Stride length in metres, Ground contact time in ms, Ground contact balance in % (left), Vertical
 * oscillation in cm, Vertical ratio in %, and Elevation gain and loss in metres.
 */
data class CompletedPeriod(
    val kind: StepKind?,
    val plannedStep: String?,
    val startOffset: Int,
    val duration: Int,
    val distance: Int,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
    val cadence: Int?,
    val strideLength: BigDecimal?,
    val groundContactTime: Int?,
    val groundContactBalance: BigDecimal?,
    val verticalOscillation: BigDecimal?,
    val verticalRatio: BigDecimal?,
    val elevationGain: Int?,
    val elevationLoss: Int?,
)

/** AGG-05's Samples every 10 seconds: Time offset (s), HR (bpm), Pace (s/km), Cadence (steps/min) and Altitude (m). */
data class CompletedSample(val offset: Int, val hr: Int?, val pace: Int?, val cadence: Int?, val altitude: Int?)
