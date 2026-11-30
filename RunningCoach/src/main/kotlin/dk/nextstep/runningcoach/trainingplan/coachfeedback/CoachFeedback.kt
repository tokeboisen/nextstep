package dk.nextstep.runningcoach.trainingplan.coachfeedback

import java.time.Instant

// Bounded context Coaching, use case "Coach feedback on completed workout":
// ProducktOwner/contexts/coaching/features/Feature-012-coach-feedback-on-completed-workout.md
//
// Both events are kept by Coach per workout, in the stream `coach-feedback:<workout-ID>`, with the version of the completion
// they assess, so the feedback follows the completion when it is undone. All feedback is kept; the latest is shown.

/** The version of TrainingParadigme/Feedback-rules.md the assessment follows (metadata Feedback rules). */
const val FEEDBACK_RULES = "Feedback-rules version 2 (2026-11-18)"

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
    ACTIVITY_FILE("Activity file"),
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
    /** Feedback-rules.md version 2: the measurements the rules calculated (F-80 – F-95). */
    val measurements: List<Measurement> = emptyList(),
    /** The quality assessment of a speed, tempo or threshold workout from an activity file (F-80 – F-84, F-88). */
    val quality: QualityAssessment? = null,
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
    /** The version of the workout's stream when it was assessed, so feedback on an undone completion is not shown. */
    val completionVersion: Long? = null,
    /** Version 8: the headline (at most 80 characters) and the reason when the verdict differs from the proposed one. */
    val headline: String? = null,
    val verdictReason: String? = null,
    /** The section "Quality session" – only for speed, tempo and threshold workouts (F-60). */
    val quality: FeedbackQuality? = null,
    /** The section "Running form" – only when the activity has running dynamics. */
    val runningForm: FeedbackRunningForm? = null,
    /** The section "Recovery". */
    val recovery: FeedbackRecovery? = null,
    /** With AI: the measurements the feedback's claims rest on (F-77). */
    val evidence: List<Evidence> = emptyList(),
    /** With AI: the prompt version, the feedback schema version and the anti-corruption layer's version (F-68). */
    val promptVersion: String? = null,
    val schemaVersion: Int? = null,
    val aclVersion: String? = null,
) {
    companion object {
        const val TYPE = "CoachFeedbackWritten"
    }
}

/** The section "Quality session" of a coach feedback (Feedback-rules.md, F-60). */
data class FeedbackQuality(
    val stimulusAchieved: StimulusAchieved,
    val pacing: Pacing,
    val repetitions: List<FeedbackRepetition>,
    val recoveries: RecoveryAssessment,
    val recoveriesComment: String?,
    val comment: String?,
)

data class FeedbackRepetition(val stepRef: String, val periodRef: String?, val assessment: RepetitionAssessment, val comment: String?)

/** The section "Running form": observations and at most one piece of advice. */
data class FeedbackRunningForm(val observations: List<String>, val advice: String?)

enum class Readiness { YES, CAUTION, NO }

/** The section "Recovery": ready for the next quality workout and advice for the next 48 hours. */
data class FeedbackRecovery(val readyForNextQuality: Readiness, val advice: String)

/** A claim in the AI's feedback and the measurement it rests on. */
data class Evidence(val claim: String, val measurement: String)
