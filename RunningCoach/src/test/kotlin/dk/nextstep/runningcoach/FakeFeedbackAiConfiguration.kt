package dk.nextstep.runningcoach

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.coachfeedback.AiFeedbackException
import dk.nextstep.runningcoach.trainingplan.coachfeedback.FeedbackAi
import dk.nextstep.runningcoach.trainingplan.coachfeedback.FeedbackText
import dk.nextstep.runningcoach.trainingplan.coachfeedback.WorkoutAssessed
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

/**
 * Feature-012 EXT-01 "Claude" in the tests: the tests never call the real AI. The key "rejected-key" is rejected as Claude
 * would reject an invalid key; any other key writes a feedback that repeats the verdict.
 */
class FakeFeedbackAi : FeedbackAi {
    override val model = "fake-claude"

    override fun write(apiKey: String, workout: Workout, assessment: WorkoutAssessed, zones: String): FeedbackText {
        if (apiKey == REJECTED_KEY) throw AiFeedbackException("the AI API key was rejected")
        return FeedbackText("AI: ${assessment.verdict.label}", listOf("AI went well"), listOf("AI adjust"), "AI next")
    }

    companion object {
        const val REJECTED_KEY = "rejected-key"
    }
}

@TestConfiguration
class FakeFeedbackAiConfiguration {
    @Bean
    @Primary
    fun fakeFeedbackAi(): FeedbackAi = FakeFeedbackAi()
}
