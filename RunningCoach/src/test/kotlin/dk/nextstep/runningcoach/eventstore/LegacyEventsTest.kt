package dk.nextstep.runningcoach.eventstore

import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/** Events recorded before the names were changed are read with today's names (LegacyEvents). */
class LegacyEventsTest {

    private val mapper = JsonMapper.builder().build()

    @Test
    fun `A recorded morning run is read as a recovery run, and a step's Garmin target as its target`() {
        val old = """{"workouts": [{"type": "MORNING_RUN", "title": "Morning run (optional)", "variant": "Short morning run",
            "definition": "Training-Recovery.md", "garminNote": null, "steps": [{"garminTarget": "HR"}]}],
            "footnote": "When fatigued, cut morning runs first"}"""

        val upcast = mapper.readTree(LegacyEvents.upcast(old))

        val workout = upcast["workouts"][0]
        assertEquals("RECOVERY", workout["type"].asString())
        assertEquals("Recovery (optional)", workout["title"].asString())
        assertEquals("Short recovery run", workout["variant"].asString())
        assertEquals(true, workout.has("structureNote"))
        assertEquals("HR", workout["steps"][0]["target"].asString())
        assertEquals("When fatigued, cut recovery runs first", upcast["footnote"].asString())
    }

    @Test
    fun `A recorded secondary workout is read as a recovery run from Training-Recovery`() {
        val old = """{"workouts": [{"type": "MORNING_RUN", "definition": "Training-EasyRun.md", "variant": "Secondary workout"},
            {"type": "EASY", "definition": "Training-EasyRun.md", "variant": "Easy run"}]}"""

        val workouts = mapper.readTree(LegacyEvents.upcast(old))["workouts"]

        assertEquals("Training-Recovery.md", workouts[0]["definition"].asString())
        assertEquals("Short recovery run", workouts[0]["variant"].asString())
        assertEquals("Training-EasyRun.md", workouts[1]["definition"].asString())
    }

    @Test
    fun `Recorded Garmin HR zones are read as HR zones`() {
        assertEquals("""{"hrZones": []}""", LegacyEvents.upcast("""{"garminZones": []}"""))
    }
}
