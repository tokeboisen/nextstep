package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.eventstore.RecordedEvent
import dk.nextstep.runningcoach.garminconnect.GarminActivity
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind
import java.math.BigDecimal
import java.time.LocalDateTime
import tools.jackson.databind.json.JsonMapper

// Bounded context Training Plan, use case "Complete workout": ProducktOwner/features/Feature-004-complete-workout.md

/**
 * EVT-02 "Workout completed". Felterne er AGG-01's Training plan, Week og Day plus workoutens ID, som
 * completion hører til (Feature-004 B2, Feature-003 "Each workout has its own ID"). Week og Day er
 * workoutens placering, da den blev completed.
 */
data class WorkoutCompleted(val trainingPlan: String, val workout: String, val week: Int, val day: Int) {
    companion object {
        const val TYPE = "WorkoutCompleted"
    }
}

/** EVT-03 "Workout completion undone". Felterne er AGG-02's Training plan, Week og Day plus workoutens ID. */
data class WorkoutCompletionUndone(val trainingPlan: String, val workout: String, val week: Int, val day: Int) {
    companion object {
        const val TYPE = "WorkoutCompletionUndone"
    }
}

/**
 * EVT-05 "Workout completed manually": AGG-04 "Completed activity" med Duration (sekunder) og Distance (km),
 * som atleten har tastet ind efter CMD-01.
 */
data class WorkoutCompletedManually(
    val trainingPlan: String,
    val workout: String,
    val duration: Long,
    val distance: BigDecimal,
) {
    companion object {
        const val TYPE = "WorkoutCompletedManually"
    }
}

/** AGG-04 "Completed activity": Duration i sekunder og Distance i km. */
data class CompletedActivity(val duration: Long, val distance: BigDecimal)

/**
 * EVT-04 "Workout completed with Garmin activity": workouten er completed med den Garmin activity, atleten valgte (CMD-03),
 * og [completedActivity] er AGG-03 "Completed activity" med felterne fra Garmin Connect (EXT-01). AGG-03's felt Workout er
 * [workout].
 */
data class WorkoutCompletedWithGarminActivity(
    val trainingPlan: String,
    val workout: String,
    val completedActivity: GarminCompletedActivity,
) {
    companion object {
        const val TYPE = "WorkoutCompletedWithGarminActivity"
    }
}

/**
 * AGG-03 "Completed activity": en løbetur fra Garmin Connect, som atleten har valgt til en workout (B15). [garminActivityId]
 * markerer aktiviteten som valgt. Felterne læses fra aktivitetens opsummering og intervaller; et felt, Garmin ikke har, er
 * null ("Fields that Garmin does not provide are left empty").
 *
 * [start] er lokal tid. [distance] er km, [duration] og [movingTime] sekunder, [averagePace] og [ltPace] sekunder pr. km og
 * [cadence] skridt pr. minut. [effort] (1–10) og [feel] (0 = very weak til 100 = very strong) er atletens egen vurdering i
 * Garmin, og [compliance] er Garmins vurdering i procent af, hvor godt workouten blev fulgt.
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
        /** AGG-03 ud fra aktiviteten, som anti-corruption layer'et har læst den fra Garmin Connect. */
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
 * AGG-03's Intervals: Kind (samme typer som Garmin-trinene: Warm-up, Run, Recovery, Rest og Cool-down), Count, Distance (km),
 * Duration (sekunder), Average pace (sekunder pr. km), Average HR og Max HR.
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
 * Feltet Completed i AGG-01 "Workout" og Completed activity (AGG-03 fra Garmin eller AGG-04 tastet af atleten),
 * genopbygget fra workoutens stream, `workout:<workout-ID>`.
 *
 * EVT-04 og EVT-05 gemmes i samme stream som EVT-02 og EVT-03, så CMD-02 fjerner Completed activity sammen med
 * completion (reglen "Undoing a completion also removes its Completed activity"), og Garmin-aktiviteten kan vælges igen.
 */
data class WorkoutCompletion(
    val workout: String,
    val version: Long,
    val completed: Boolean,
    /** AGG-04, som atleten har tastet i VIEW-05 (EVT-05). */
    val completedActivity: CompletedActivity?,
    /** AGG-03 fra Garmin Connect (EVT-04). */
    val garminActivity: GarminCompletedActivity? = null,
) {
    companion object {
        const val STREAM_PREFIX = "workout:"

        fun streamId(workout: String) = STREAM_PREFIX + workout

        fun from(workout: String, events: List<RecordedEvent>, jsonMapper: JsonMapper): WorkoutCompletion =
            events.fold(WorkoutCompletion(workout, 0L, completed = false, completedActivity = null)) { state, event ->
                when (event.type) {
                    WorkoutCompleted.TYPE -> state.copy(completed = true, completedActivity = null, garminActivity = null)
                    WorkoutCompletedWithGarminActivity.TYPE -> {
                        val data = jsonMapper.readValue(event.data, WorkoutCompletedWithGarminActivity::class.java)
                        state.copy(completed = true, completedActivity = null, garminActivity = data.completedActivity)
                    }
                    WorkoutCompletedManually.TYPE -> {
                        val data = jsonMapper.readValue(event.data, WorkoutCompletedManually::class.java)
                        state.copy(completedActivity = CompletedActivity(data.duration, data.distance))
                    }
                    WorkoutCompletionUndone.TYPE -> state.copy(completed = false, completedActivity = null, garminActivity = null)
                    else -> state
                }.copy(version = event.version)
            }
    }
}
