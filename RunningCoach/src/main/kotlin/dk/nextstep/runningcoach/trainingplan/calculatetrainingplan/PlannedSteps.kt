package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import java.math.BigDecimal

/**
 * A planned activity step with repetitions expanded, so each repetition can be matched to a period of the completed
 * activity (Feature-004 AGG-05) and assessed (Feedback-rules.md, section 3a). [ref] is the local reference the coach
 * feedback and the AI use (F-73): `S1` for step 1, `S2.3` for the run of the 3rd repetition of step 2, `S2.3b` for the
 * 2nd step (e.g. the recovery) inside that repetition. [pace] is seconds per km (a single pace gives a range of one value),
 * [hr] beats per minute; an open end is null.
 */
data class PlannedStepRef(
    val ref: String,
    val kind: StepKind,
    val durationSec: Int?,
    val distanceM: Int?,
    val pace: IntRange?,
    val hrLow: Int?,
    val hrHigh: Int?,
    /** The number of the repetition (1, 2, …) for a step inside a repeat; null outside. */
    val repetition: Int? = null,
)

object PlannedSteps {

    fun flatten(workout: Workout): List<PlannedStepRef> = workout.steps.flatMapIndexed { index, step ->
        val number = step.number ?: (index + 1)
        val inner = step.steps
        if (step.repeat != null && inner != null) {
            (1..step.repeat).flatMap { repetition ->
                inner.mapIndexedNotNull { innerIndex, s ->
                    val kind = s.kind ?: return@mapIndexedNotNull null
                    val suffix = if (innerIndex == 0) "" else ('a' + innerIndex).toString()
                    ref("S$number.$repetition$suffix", kind, s, repetition)
                }
            }
        } else {
            listOfNotNull(step.kind?.let { ref("S$number", it, step, null) })
        }
    }

    /** True when the workout has repetitions: a run that follows a recovery or a rest. */
    fun hasRepetitions(steps: List<PlannedStepRef>): Boolean = steps.any { it.repetition != null && it.kind == StepKind.RUN }

    private fun ref(ref: String, kind: StepKind, step: Step, repetition: Int?): PlannedStepRef {
        val (durationSec, distanceM) = duration(step.duration)
        val (hrLow, hrHigh) = hr(step.hr)
        return PlannedStepRef(ref, kind, durationSec, distanceM, pace(step.pace), hrLow, hrHigh, repetition)
    }

    /** "15:00" → 900 s; "1:10:00" → 4200 s; "400 m" → 400 m; "1 km" or "2,5 km" → metres. */
    fun duration(text: String?): Pair<Int?, Int?> {
        val t = text?.trim()?.lowercase() ?: return null to null
        Regex("""^(\d+(?:[.,]\d+)?)\s*km$""").find(t)?.let { return null to BigDecimal(it.groupValues[1].replace(',', '.')).multiply(BigDecimal(1000)).toInt() }
        Regex("""^(\d+)\s*m$""").find(t)?.let { return null to it.groupValues[1].toInt() }
        Regex("""^(?:(\d+):)?(\d+):(\d{2})$""").find(t)?.let {
            val (h, m, s) = it.destructured
            return ((h.toIntOrNull() ?: 0) * 3600 + m.toInt() * 60 + s.toInt()) to null
        }
        return null to null
    }

    /** "4:30" → 270..270; "4:40–4:45" → 280..285; anything else (e.g. "easy") → null. */
    fun pace(text: String?): IntRange? {
        val values = Regex("""(\d+):(\d{2})""").findAll(text ?: return null).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        return when (values.size) {
            0 -> null
            1 -> values[0]..values[0]
            else -> minOf(values[0], values[1])..maxOf(values[0], values[1])
        }
    }

    /** "155–165" → (155, 165); "<140" or "≤ 140" → (null, 139/140); ">170" → (171, null). */
    fun hr(text: String?): Pair<Int?, Int?> {
        val t = text?.trim() ?: return null to null
        val numbers = Regex("""\d+""").findAll(t).map { it.value.toInt() }.toList()
        return when {
            numbers.isEmpty() -> null to null
            t.startsWith("<") -> null to numbers[0] - 1
            t.startsWith("≤") -> null to numbers[0]
            t.startsWith(">") -> numbers[0] + 1 to null
            t.startsWith("≥") -> numbers[0] to null
            numbers.size >= 2 -> numbers[0] to numbers[1]
            else -> numbers[0] to numbers[0]
        }
    }
}
