package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.garminconnect.GarminActivity
import dk.nextstep.runningcoach.trainingplan.coachfeedback.CoachFeedbackWritten
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import java.math.BigDecimal
import java.time.LocalDateTime
import tools.jackson.databind.json.JsonMapper

// Bounded context Training Plan, use case "Complete workout": ProducktOwner/features/Feature-004-complete-workout.md

/**
 * EVT-02 "Workout completed". The fields are AGG-01's Training plan, Week and Day plus the workout's ID, which
 * completion belongs to (Feature-004 B2, Feature-003 "Each workout has its own ID"). Week and Day are
 * the workout's position when it was completed.
 */
data class WorkoutCompleted(val trainingPlan: String, val workout: String, val week: Int, val day: Int) {
    companion object {
        const val TYPE = "WorkoutCompleted"
    }
}

/** EVT-03 "Workout completion undone". The fields are AGG-02's Training plan, Week and Day plus the workout's ID. */
data class WorkoutCompletionUndone(val trainingPlan: String, val workout: String, val week: Int, val day: Int) {
    companion object {
        const val TYPE = "WorkoutCompletionUndone"
    }
}

/**
 * EVT-05 "Workout completed manually": AGG-04 "Completed activity" with Duration (seconds) and Distance (km), and the
 * optional Effort (RPE 1–10) and Feel (0, 25, 50, 75 or 100 as in Garmin: Very weak to Very strong), which the athlete has
 * entered after CMD-01.
 */
data class WorkoutCompletedManually(
    val trainingPlan: String,
    val workout: String,
    val duration: Long,
    val distance: BigDecimal,
    val effort: Int? = null,
    val feel: Int? = null,
) {
    companion object {
        const val TYPE = "WorkoutCompletedManually"
    }
}

/** AGG-04 "Completed activity": Duration in seconds, Distance in km, Effort (RPE 1–10) and Feel (0–100 in steps of 25). */
data class CompletedActivity(val duration: Long, val distance: BigDecimal, val effort: Int? = null, val feel: Int? = null)

/**
 * EVT-04 "Workout completed with Garmin activity": the workout is completed with the Garmin activity the athlete chose
 * (CMD-03), and [completedActivity] is AGG-03 "Completed activity" with the fields from Garmin Connect (EXT-01). AGG-03's
 * field Workout is [workout].
 */
data class WorkoutCompletedWithGarminActivity(
    val trainingPlan: String,
    val workout: String,
    val completedActivity: GarminCompletedActivity,
    /** Version 29: the activity's original FIT file from Garmin, read like an uploaded file; null when Garmin gave none. */
    val fileActivity: FileCompletedActivity? = null,
) {
    companion object {
        const val TYPE = "WorkoutCompletedWithGarminActivity"
    }
}

/**
 * AGG-03 "Completed activity": a run from Garmin Connect that the athlete has chosen for a workout (B15).
 * [garminActivityId] marks the activity as chosen. The fields are read from the activity's summary and intervals; a field
 * Garmin does not have is null ("Fields that Garmin does not provide are left empty").
 *
 * [start] is local time. [distance] is km, [duration] and [movingTime] seconds, [averagePace] and [ltPace] seconds per km
 * and [cadence] steps per minute. [effort] (1–10) and [feel] (0 = very weak to 100 = very strong) are the athlete's own
 * rating in Garmin, and [compliance] is Garmin's rating in percent of how well the workout was followed.
 */
data class GarminCompletedActivity(
    val garminActivityId: Long,
    val name: String?,
    val activityType: String?,
    val start: LocalDateTime?,
    val workoutName: String?,
    val distance: BigDecimal?,
    val duration: Long?,
    val movingTime: Long?,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
    val cadence: Int?,
    val trainingLoad: BigDecimal?,
    val aerobicEffect: BigDecimal?,
    val anaerobicEffect: BigDecimal?,
    val effort: Int?,
    val feel: Int?,
    val compliance: Int?,
    val ltHr: Int?,
    val ltPace: Int?,
    val intervals: List<CompletedInterval>,
) {
    companion object {
        /** AGG-03 from the activity as the anti-corruption layer has read it from Garmin Connect. */
        fun from(activity: GarminActivity) = GarminCompletedActivity(
            garminActivityId = activity.id,
            name = activity.name,
            activityType = activity.activityType,
            start = activity.start,
            workoutName = activity.workoutName,
            distance = activity.distance,
            duration = activity.duration,
            movingTime = activity.movingTime,
            averagePace = activity.averagePace,
            averageHr = activity.averageHr,
            maxHr = activity.maxHr,
            cadence = activity.cadence,
            trainingLoad = activity.trainingLoad,
            aerobicEffect = activity.aerobicEffect,
            anaerobicEffect = activity.anaerobicEffect,
            effort = activity.effort,
            feel = activity.feel,
            compliance = activity.compliance,
            ltHr = activity.ltHr,
            ltPace = activity.ltPace,
            intervals = activity.intervals.map {
                CompletedInterval(StepKind.valueOf(it.kind.name), it.count, it.distance, it.duration, it.averagePace, it.averageHr, it.maxHr)
            },
        )
    }
}

/**
 * AGG-03's Intervals: Kind (the same kinds as the activity steps: Warm-up, Run, Recovery, Rest and Cool-down), Count,
 * Distance (km), Duration (seconds), Average pace (seconds per km), Average HR and Max HR.
 */
data class CompletedInterval(
    val kind: StepKind,
    val count: Int?,
    val distance: BigDecimal?,
    val duration: Long?,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
)

/**
 * The field Completed in AGG-01 "Workout" and Completed activity (AGG-03 from Garmin or AGG-04 entered by the athlete),
 * rebuilt from the workout's stream, `workout:<workout-ID>`.
 *
 * EVT-04 and EVT-05 are recorded in the same stream as EVT-02 and EVT-03, so CMD-02 removes the Completed activity together
 * with the completion (the rule "Undoing a completion also removes its Completed activity"), and the Garmin activity can
 * be chosen again.
 */
data class WorkoutCompletion(
    val workout: String,
    val version: Long,
    val completed: Boolean,
    /** AGG-04, which the athlete has entered in VIEW-05 (EVT-05). */
    val completedActivity: CompletedActivity?,
    /** AGG-03 from Garmin Connect (EVT-04). */
    val garminActivity: GarminCompletedActivity? = null,
    /** Feature-012: the latest coach feedback on the Completed activity since it was completed ([WorkoutCompletions]). */
    val coachFeedback: CoachFeedbackWritten? = null,
    /** The version of the latest EVT-02/EVT-04/EVT-06 that completed the workout; 0 when it has never been completed. */
    val completedVersion: Long = 0L,
    /** AGG-05: the Completed activity from an activity file (EVT-06); null otherwise. */
    val fileActivity: FileCompletedActivity? = null,
) {
    companion object {
        const val STREAM_PREFIX = "workout:"

        fun streamId(workout: String) = STREAM_PREFIX + workout

        /**
         * Feature-012: the coach feedback on the workout is recorded by Coach in its own stream, `coach-feedback:<workout-ID>`
         * (WorkoutAssessed and CoachFeedbackWritten), and the Athlete app reads it from there.
         */
        fun coachFeedbackStreamId(workout: String) = "coach-feedback:$workout"

        fun from(workout: String, events: List<RecordedEvent>, jsonMapper: JsonMapper): WorkoutCompletion =
            events.fold(WorkoutCompletion(workout, 0L, completed = false, completedActivity = null)) { state, event ->
                when (event.type) {
                    WorkoutCompleted.TYPE -> state.copy(completed = true, completedActivity = null, garminActivity = null, fileActivity = null, coachFeedback = null, completedVersion = event.version)
                    WorkoutCompletedWithGarminActivity.TYPE -> {
                        val data = jsonMapper.readValue(event.data, WorkoutCompletedWithGarminActivity::class.java)
                        state.copy(completed = true, completedActivity = null, garminActivity = data.completedActivity, fileActivity = data.fileActivity, coachFeedback = null, completedVersion = event.version)
                    }
                    WorkoutCompletedWithActivityFile.TYPE -> {
                        val data = jsonMapper.readValue(event.data, WorkoutCompletedWithActivityFile::class.java)
                        state.copy(completed = true, completedActivity = null, garminActivity = null, fileActivity = data.completedActivity, coachFeedback = null, completedVersion = event.version)
                    }
                    WorkoutCompletedManually.TYPE -> {
                        val data = jsonMapper.readValue(event.data, WorkoutCompletedManually::class.java)
                        state.copy(completedActivity = CompletedActivity(data.duration, data.distance, data.effort, data.feel))
                    }
                    WorkoutCompletionUndone.TYPE -> state.copy(completed = false, completedActivity = null, garminActivity = null, fileActivity = null, coachFeedback = null)
                    else -> state
                }.copy(version = event.version)
            }
    }
}
