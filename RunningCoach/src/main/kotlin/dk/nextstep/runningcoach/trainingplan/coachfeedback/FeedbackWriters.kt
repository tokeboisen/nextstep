package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout

// Bounded context Coaching, use case "Coach feedback on completed workout":
// ProducktOwner/contexts/coaching/features/Feature-012-coach-feedback-on-completed-workout.md

/**
 * What the coach writes, with AI (CMD-02) or from templates (CMD-03) – the structure of Feedback-rules.md F-60: the overall
 * verdict with a headline and a summary, Went well, Adjust, the sections Quality session, Running form and Recovery, Next
 * workouts and Not assessed.
 */
data class CoachText(
    val verdict: Verdict,
    val verdictReason: String?,
    val headline: String,
    val summary: String,
    val wentWell: List<String>,
    val adjust: List<String>,
    val quality: FeedbackQuality?,
    val runningForm: FeedbackRunningForm?,
    val recovery: FeedbackRecovery,
    val nextWorkouts: String,
    val notAssessed: List<String>,
    val evidence: List<Evidence>,
)

/** CMD-03 "Write feedback from templates" (Feedback-rules.md, F-60 – F-62): the same structure, with the proposed verdict. */
object FeedbackTemplates {

    private val FATIGUE = setOf("F-50", "F-51", "F-54", "F-55", "F-84", "F-90")
    private val RUNNING_FORM = setOf("F-90", "F-91", "F-92", "F-93", "F-94", "F-95")

    fun write(workout: Workout, assessment: WorkoutAssessed): CoachText {
        val f = assessment.findings
        val headline = when (assessment.verdict) {
            Verdict.AS_PLANNED -> "${workout.title}: run as planned"
            Verdict.TOO_HARD -> "${workout.title}: harder than planned"
            Verdict.TOO_EASY -> "${workout.title}: easier than planned"
            Verdict.INCOMPLETE -> "${workout.title}: not completed as planned"
        }.take(80)
        val summary = buildString {
            append(
                when (assessment.verdict) {
                    Verdict.AS_PLANNED -> "${workout.title} was run as planned."
                    Verdict.TOO_HARD -> "${workout.title} was run harder than planned."
                    Verdict.TOO_EASY -> "${workout.title} was run easier than planned."
                    Verdict.INCOMPLETE -> "${workout.title} was not completed as planned."
                },
            )
            f.firstOrNull { it.rule == "F-88" }?.let { append(" ").append(it.text) }
        }
        val wentWell = f.filter { it.assessment == Assessment.GOOD && it.rule !in RUNNING_FORM }.take(3).map { it.text }
            .ifEmpty { listOf("You completed the workout.") }
        val adjust = (f.filter { it.assessment == Assessment.TOO_HARD || it.assessment == Assessment.TOO_EASY } +
            f.filter { it.assessment == Assessment.DEVIATION && it.rule !in RUNNING_FORM }).distinct().take(3).map { it.text }
        val fatigue = f.any { it.rule in FATIGUE && it.assessment != Assessment.GOOD }
        val next = buildString {
            append(
                when (assessment.verdict) {
                    Verdict.TOO_HARD -> "Run the next workouts at the planned pace and HR – hold back at the start, and keep the days in between easy."
                    Verdict.TOO_EASY -> "Aim for the target in the next workout of this type."
                    Verdict.INCOMPLETE -> "Do not make up for it. Run the next workouts as planned."
                    Verdict.AS_PLANNED -> "Continue with the plan."
                },
            )
            if (fatigue) append(" Signs of fatigue: cut recovery runs first, then Sunday volume; quality workouts are protected.")
        }
        val quality = assessment.quality?.let { q ->
            FeedbackQuality(
                stimulusAchieved = q.stimulusAchieved,
                pacing = q.pacing,
                repetitions = q.repetitions.map { FeedbackRepetition(it.stepRef, it.periodRef, it.assessment, repetitionComment(it)) },
                recoveries = q.recoveries,
                recoveriesComment = f.firstOrNull { it.rule == "F-84" }?.text,
                comment = f.firstOrNull { it.rule == "F-88" }?.text,
            )
        }
        val form = f.filter { it.rule in RUNNING_FORM }
        val runningForm = form.takeIf { it.isNotEmpty() }?.let {
            FeedbackRunningForm(
                observations = it.take(3).map { finding -> finding.text },
                advice = when {
                    it.any { x -> x.rule == "F-92" && x.assessment == Assessment.DEVIATION } -> "Have the uneven balance checked if it persists."
                    it.any { x -> x.rule == "F-90" } -> "When you tire, think short, quick steps to keep the cadence up."
                    it.any { x -> x.rule == "F-93" } -> "Shorten the stride a little and land under the body."
                    else -> null
                },
            )
        }
        val readiness = when {
            assessment.verdict == Verdict.TOO_HARD && fatigue -> Readiness.NO
            assessment.verdict == Verdict.TOO_HARD || fatigue -> Readiness.CAUTION
            else -> Readiness.YES
        }
        val recovery = FeedbackRecovery(
            readyForNextQuality = readiness,
            advice = when (readiness) {
                Readiness.YES -> "Recover as planned: easy running and sleep before the next quality workout."
                Readiness.CAUTION -> "Keep the next 48 hours easy and listen to the body before the next quality workout."
                Readiness.NO -> "Take the next 48 hours easy or rest; move the next quality workout if you still feel tired."
            },
        )
        return CoachText(
            verdict = assessment.verdict,
            verdictReason = null,
            headline = headline,
            summary = summary,
            wentWell = wentWell,
            adjust = adjust,
            quality = quality,
            runningForm = runningForm,
            recovery = recovery,
            nextWorkouts = next,
            notAssessed = assessment.notAssessed,
            evidence = emptyList(),
        )
    }

    private fun repetitionComment(r: RepetitionResult): String = when (r.assessment) {
        RepetitionAssessment.ON_TARGET -> "On target."
        RepetitionAssessment.TOO_FAST -> "${-(r.paceDeltaSecPerKm ?: 0)} s/km faster than the target."
        RepetitionAssessment.TOO_SLOW -> "${r.paceDeltaSecPerKm ?: 0} s/km slower than the target."
        RepetitionAssessment.HR_TOO_HIGH -> "HR ${r.averageHr} above the zone."
        RepetitionAssessment.MISSING -> "Not found in the activity."
    }
}

/** EXT-01 "ChatGPT" could not write a valid feedback; [reason] is shown in the feedback model (Feedback-rules.md, F-64). */
class AiFeedbackException(val reason: String) : RuntimeException(reason)

/**
 * CMD-02 "Write feedback with AI" → EXT-01, behind the anti-corruption layer ([AiCoachAcl]): it gets the input the ACL has
 * built and answers the feedback as JSON by the ACL's schema. Replaced by a fake in the tests.
 */
interface FeedbackAi {
    /** The AI model's ID, recorded with the feedback. */
    val model: String

    /** The version of the instructions (system prompt), recorded with the feedback (F-75). */
    val promptVersion: String

    /** Sends [input] with the [schema] and returns the answer's JSON text; throws [AiFeedbackException]. */
    fun write(input: String, schema: Map<String, Any?>): String
}
