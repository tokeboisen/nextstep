package dk.nextstep.runningcoach.trainingplan.coachfeedback

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.StopReason
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/** The text of a coach feedback (AGG-02/AGG-03: Summary, Went well, Adjust and Next workouts). */
@JvmRecord
data class FeedbackText(val summary: String, val wentWell: List<String>, val adjust: List<String>, val nextWorkouts: String)

/** CMD-03 "Write feedback from templates" (Feedback-rules.md, F-60 – F-62). */
object FeedbackTemplates {

    private val FATIGUE = setOf("F-50", "F-54", "F-55")

    fun write(workout: Workout, assessment: WorkoutAssessed): FeedbackText {
        val f = assessment.findings
        val summary = when (assessment.verdict) {
            Verdict.AS_PLANNED -> "${workout.title}: run as planned."
            Verdict.TOO_HARD -> "${workout.title}: run harder than planned."
            Verdict.TOO_EASY -> "${workout.title}: run easier than planned."
            Verdict.INCOMPLETE -> "${workout.title}: not completed as planned."
        }
        val wentWell = f.filter { it.assessment == Assessment.GOOD }.take(2).map { it.text }
            .ifEmpty { listOf("You completed the workout.") }
        val adjust = (f.filter { it.assessment == Assessment.TOO_HARD || it.assessment == Assessment.TOO_EASY } +
            f.filter { it.assessment == Assessment.DEVIATION }).distinct().take(2).map { it.text }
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
        return FeedbackText(summary, wentWell, adjust, next)
    }
}

/** EXT-01 "Claude" could not write the feedback; [reason] is shown in the feedback model (Feedback-rules.md, F-64). */
class AiFeedbackException(val reason: String) : RuntimeException(reason)

/** CMD-02 "Write feedback with AI" → EXT-01. Replaced by a fake in the tests. */
interface FeedbackAi {
    /** The AI model's ID, recorded with the feedback. */
    val model: String

    /** Writes the feedback from the assessment, the planned workout and the zones; throws [AiFeedbackException]. */
    fun write(apiKey: String, workout: Workout, assessment: WorkoutAssessed, zones: String): FeedbackText
}

/**
 * EXT-01 "Claude": Anthropic's Claude API with the athlete's AI API key. Claude only formulates the feedback from the
 * assessment and must keep the verdict and the findings (F-63). The athlete's name, email and other personal data are never
 * sent.
 */
@Component
class ClaudeFeedbackAi(
    @Value("\${runningcoach.ai.model:claude-opus-5-5}") override val model: String,
    private val jsonMapper: JsonMapper,
) : FeedbackAi {

    override fun write(apiKey: String, workout: Workout, assessment: WorkoutAssessed, zones: String): FeedbackText {
        val client = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
        try {
            val params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .system(SYSTEM)
                .outputConfig(FeedbackText::class.java)
                .addUserMessage(prompt(workout, assessment, zones))
                .build()
            val response = client.messages().create(params)
            if (response.stopReason().map { it == StopReason.REFUSAL }.orElse(false)) throw AiFeedbackException("the AI declined to write it")
            return response.content().stream().flatMap { it.text().stream() }.map { it.text() }.findFirst()
                .orElseThrow { AiFeedbackException("the AI gave no feedback") }
        } catch (e: AiFeedbackException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw AiFeedbackException("the AI API key was rejected")
        } catch (e: PermissionDeniedException) {
            throw AiFeedbackException("the AI API key was rejected")
        } catch (e: RateLimitException) {
            throw AiFeedbackException("the AI service was busy")
        } catch (e: AnthropicServiceException) {
            throw AiFeedbackException("the AI service did not answer")
        } catch (e: AnthropicIoException) {
            throw AiFeedbackException("the AI service could not be reached")
        } finally {
            client.close()
        }
    }

    private fun prompt(workout: Workout, assessment: WorkoutAssessed, zones: String): String =
        """
        Write the coach feedback on this completed workout from the assessment below.

        Planned workout:
        ${jsonMapper.writeValueAsString(mapOf("type" to workout.type, "title" to workout.title, "summary" to workout.summary, "pace" to workout.pace, "hr" to workout.hr, "totalTime" to workout.totalTime, "distance" to workout.distance))}

        Athlete's zones:
        $zones

        Assessment (the verdict and the findings are final):
        ${jsonMapper.writeValueAsString(assessment)}
        """.trimIndent()

    private companion object {
        val SYSTEM = """
            You are an expert running coach writing short feedback on one completed workout.
            Keep the verdict and the findings of the assessment exactly as given: do not add criteria, numbers or LT values,
            and never propose new LT values – LT is only changed after races.
            summary: one sentence with the verdict. wentWell: one or two points from findings assessed GOOD.
            adjust: one or two points from findings assessed TOO_HARD, TOO_EASY or DEVIATION, most important first (empty if none).
            nextWorkouts: one or two sentences on what it means for the next workouts; when a finding shows signs of fatigue,
            say to cut recovery runs first, then Sunday volume, and that quality workouts are protected.
            Give numbers as planned and actual. Be concrete, encouraging and short. Write in English.
        """.trimIndent()
    }
}
