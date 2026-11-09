package dk.nextstep.runningcoach.trainingplan.coachfeedback

import java.time.Instant

// Bounded context Training Plan, use case "Coach feedback on completed workout":
// ProducktOwner/contexts/training-plan/features/Feature-012-coach-feedback-on-completed-workout.md
//
// Both events are stored on the Completed activity (AGG-01 to AGG-03, the entity Coach feedback), in the workout's stream
// `workout:<workout-ID>` together with the completion (Feature-004), so the feedback follows the completion when it is
// undone. All feedback is kept; the latest is shown.

/** The version of TrainingParadigme/Feedback-rules.md the assessment follows (metadata Feedback rules). */
const val FEEDBACK_RULES = "Feedback-rules 2026-11-09"

/** Verdict (Feedback-rules.md, F-10 – F-13). */
enum class Verdict(val label: String) {
    AS_PLANNED("As planned"),
    TOO_HARD("Too hard"),
    TOO_EASY("Too easy"),
    INCOMPLETE("Incomplete"),
}

/** A finding's assessment: Good, a Deviation, Too hard, Too easy or Info (Feedback-rules.md, Terms). */
enum class Assessment { GOOD, DEVIATION, TOO_HARD, TOO_EASY, INFO }

/** Data basis (F-01, F-02). */
enum class DataBasis(val label: String) {
    GARMIN_SUMMARY("Garmin summary"),
    ENTERED("Entered by the athlete"),
}

/** Findings › Criterion, Planned, Actual and Assessment. [rule] is the rule in Feedback-rules.md, e.g. "F-21". */
data class Finding(val rule: String, val criterion: String, val planned: String?, val actual: String?, val assessment: Assessment, val text: String)

/**
 * EVT-03 "Workout assessed" (AGG-01 Completed activity › Coach feedback: Verdict, Findings, Not assessed, Data basis and
 * Feedback rules), made by CMD-01 "Assess workout".
 */
data class WorkoutAssessed(
    val trainingPlan: String,
    val workout: String,
    val verdict: Verdict,
    val findings: List<Finding>,
    val notAssessed: List<String>,
    val dataBasis: DataBasis,
    val feedbackRules: String,
) {
    companion object {
        const val TYPE = "WorkoutAssessed"
    }
}

/** Feedback model: written from templates or with AI (Feature-012, metadata). */
enum class FeedbackModel { TEMPLATES, AI }

/**
 * EVT-04 and EVT-05 "Coach feedback written" (AGG-02/AGG-03 Completed activity › Coach feedback: Summary, Went well, Adjust,
 * Next workouts, Feedback model, AI model and Written at). [reason] says why the feedback was written from templates although
 * the athlete chose AI. The verdict, data basis and feedback rules repeat the assessment it was written from.
 */
data class CoachFeedbackWritten(
    val trainingPlan: String,
    val workout: String,
    val summary: String,
    val wentWell: List<String>,
    val adjust: List<String>,
    val nextWorkouts: String,
    val verdict: Verdict,
    val dataBasis: DataBasis,
    val notAssessed: List<String>,
    val feedbackModel: FeedbackModel,
    val aiModel: String?,
    val reason: String?,
    val feedbackRules: String,
    val writtenAt: Instant,
) {
    companion object {
        const val TYPE = "CoachFeedbackWritten"
    }
}
