package dk.nextstep.runningcoach.eventstore

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/**
 * Translates events recorded before names were changed, so they are read with today's names. The event store is
 * append-only, so the stored events are never changed; they are translated when they are read.
 *
 * - The workout type "Morning run" is now "Recovery", and a secondary session is always a recovery run
 *   (Training-Recovery.md, variant "Short recovery run").
 * - Only imports from Garmin are named after Garmin: a step's "Garmin target" is now its target, a workout's "Garmin
 *   note" its structure note, and the Garmin HR zones are the HR zones.
 */
object LegacyEvents {

    private val mapper = JsonMapper.builder().build()

    /** JSON keys, and texts that were recorded in training plans, in the order they are replaced. */
    private val RENAMED = listOf(
        "\"garminTarget\"" to "\"target\"",
        "\"garminNote\"" to "\"structureNote\"",
        "\"garminZones\"" to "\"hrZones\"",
        "\"MORNING_RUN\"" to "\"RECOVERY\"",
        "Morning run (optional)" to "Recovery (optional)",
        "Short morning run" to "Short recovery run",
        "Long morning run" to "Long recovery run",
        "Morning runs" to "Recovery runs",
        "morning runs" to "recovery runs",
        "Morning run" to "Recovery run",
        "morning run" to "recovery run",
    )

    private const val SECONDARY_WORKOUT = "Secondary workout"

    fun upcast(data: String): String {
        val renamed = RENAMED.fold(data) { s, (old, new) -> s.replace(old, new) }
        return if (renamed.contains("\"$SECONDARY_WORKOUT\"")) secondarySessions(renamed) else renamed
    }

    /** A secondary session from Training-EasyRun.md ("Secondary workout") is a recovery run from Training-Recovery.md. */
    private fun secondarySessions(data: String): String {
        val tree = mapper.readTree(data)
        fun visit(node: JsonNode) {
            if (node is ObjectNode && node.path("variant").asString("") == SECONDARY_WORKOUT) {
                node.put("definition", "Training-Recovery.md")
                node.put("variant", "Short recovery run")
            }
            node.forEach(::visit)
        }
        visit(tree)
        return mapper.writeValueAsString(tree)
    }
}
