package dk.nextstep.runningcoach

import dk.nextstep.runningcoach.trainingplan.coachfeedback.AiFeedbackException
import dk.nextstep.runningcoach.trainingplan.coachfeedback.FeedbackAi
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-012 EXT-01 "ChatGPT" in the tests: the tests never call the real AI. It answers a valid feedback by the
 * anti-corruption layer's schema from the input – the proposed verdict and the measured steps – and keeps the latest input,
 * so the tests can check what would have been sent. [next] makes the next answer misbehave.
 */
class FakeFeedbackAi : FeedbackAi {
    override val model = "fake-chatgpt"
    override val promptVersion = "fake-prompt"

    enum class Next { VALID, INVENTED_NUMBER, DIAGNOSIS, KEY_REJECTED }

    override fun write(input: String, schema: Map<String, Any?>): String {
        lastInput = input
        val behaviour = next
        next = Next.VALID
        if (behaviour == Next.KEY_REJECTED) throw AiFeedbackException("NextStep's AI key was rejected")
        val data = mapper.readTree(input)
        val verdict = data.path("proposedVerdict").asString()
        val label = mapOf("AS_PLANNED" to "As planned", "TOO_HARD" to "Too hard", "TOO_EASY" to "Too easy", "INCOMPLETE" to "Incomplete").getValue(verdict)
        val quality = data.path("planned").path("type").asString() in setOf("SPEED", "THRESHOLD", "TEMPO")
        val runs = data.path("performed").path("periods").values().filter { it.path("kind").asString() == "RUN" && it.has("stepRef") }
        val summary = when (behaviour) {
            Next.INVENTED_NUMBER -> "Repetition 3 was run at 3:55 per km."
            Next.DIAGNOSIS -> "This looks like shin splints."
            else -> "The coach's summary."
        }
        val answer = mapOf(
            "schemaVersion" to 1,
            "overall" to mapOf("verdict" to verdict, "verdictReason" to null, "headline" to "AI: $label", "summary" to summary),
            "wentWell" to listOf("AI went well"),
            "adjust" to listOf("AI adjust"),
            "quality" to if (quality && runs.isNotEmpty()) mapOf(
                "stimulusAchieved" to "YES",
                "pacing" to "EVEN",
                "repetitions" to runs.map { mapOf("stepRef" to it.path("stepRef").asString(), "periodRef" to it.path("ref").asString(), "assessment" to "ON_TARGET", "comment" to null) },
                "recoveries" to mapOf("assessment" to "ENOUGH", "comment" to null),
                "comment" to null,
            ) else null,
            "runningForm" to null,
            "recovery" to mapOf("readyForNextQuality" to "YES", "advice" to "Easy running and sleep."),
            "nextWorkouts" to "AI next",
            "notAssessed" to data.path("notAssessed").values().map { it.asString() },
            "evidence" to emptyList<Any>(),
        )
        return mapper.writeValueAsString(answer)
    }

    companion object {
        private val mapper = JsonMapper.builder().build()

        /** What the next answer does; it goes back to [Next.VALID] after one answer. */
        @Volatile
        var next: Next = Next.VALID

        /** The latest input the coach would have sent to the AI. */
        @Volatile
        var lastInput: String? = null
    }
}

@TestConfiguration
class FakeFeedbackAiConfiguration {
    @Bean
    @Primary
    fun fakeFeedbackAi(): FeedbackAi = FakeFeedbackAi()
}
