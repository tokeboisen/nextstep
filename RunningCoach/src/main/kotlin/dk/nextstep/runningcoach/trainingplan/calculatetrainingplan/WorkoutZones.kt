package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.PaceRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.Zone
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import java.math.BigDecimal
import java.math.RoundingMode

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * Zoner med de værdier, de er beregnet fra (Feature-002 AGG-04 og EVT-05 "Athlete zones calculated"). [ltPace] er
 * sekunder pr. km.
 */
data class ZoneValues(val ltHr: Int, val ltPace: Int, val maxHr: Int, val zones: List<Zone>) {
    companion object {
        /** Zonerne, som den importerede training plan er lavet efter (Athlete-zones.md: LT HR 169, LT pace 4:29, max HR 189). */
        val IMPORTED_PLAN: ZoneValues = of(TrainingPlanImport.BASIS_LT_HR, TrainingPlanImport.BASIS_LT_PACE, TrainingPlanImport.BASIS_MAX_HR)

        /** Zonerne for LT HR, LT pace og max HR efter reglerne i Feature-002 (CMD-04). */
        fun of(ltHr: Int, ltPace: Int, maxHr: Int) = ZoneValues(ltHr, ltPace, maxHr, AthleteZones.calculate(ltHr, ltPace, maxHr).zones)
    }
}

/**
 * CMD-01 "Calculate workouts", reglen "Pace and HR come from the athlete's current zones (Feature-002) … Every step has a
 * zone, a pace and an HR from the athlete's current zones" (AGG-02).
 *
 * Den importerede training plans trin har ingen Zone. Trinets zone findes ud fra dets pace og HR i de zoner, planen er
 * lavet efter ([ZoneValues.IMPORTED_PLAN]):
 *
 * - Pace først: midten af trinets pace (f.eks. 4:36,5 for "4:34–4:39"; "<4:14" er lige under 4:14) skal ligge i præcis
 *   én zone med pace.
 * - Ellers HR: midten af trinets puls ("159–164", "<130" er 129, ">169" er 170) skal ligge i præcis én zone med puls.
 * - Ellers har trinet ingen zone, og dets pace og HR bliver, som de er (f.eks. 20″ i 10-20-30: "4:50–5:15" og "Styres ikke
 *   på 20″", som Training-10-20-30.md angiver som "typisk", ikke ud fra LT).
 *
 * Et trin med en zone får pace og HR fra atletens nuværende zoner med samme placering i zonen: alle zoners pace er LT pace
 * plus en fast forskel, så hver pace i trinet flyttes lige så meget som LT pace. Pulsgrænser, der er zonegrænser i de gamle
 * zoner, bliver de samme grænser i de nye; max HR bliver den nye max HR; andre pulstal (f.eks. "<140") beholder deres
 * procent af LT HR (Feature-002: zonerne er procenter af LT HR). Tekst bliver stående (f.eks. "Gang/let jog").
 *
 * Teksterne, der gentager workoutens pace, HR og splits (Summary, trinenes Note, Splits, Target time og Garmin note), følger
 * med, så de passer til de nye værdier. Control rules ændres ikke.
 */
class WorkoutZones(
    private val basis: ZoneValues = ZoneValues.IMPORTED_PLAN,
    private val current: ZoneValues = basis,
) {

    private val paceDelta = current.ltPace - basis.ltPace

    /** Pulsgrænserne i [basis] → de samme grænser i [current]. */
    private val hrBoundaries: Map<Int, Int> = buildMap {
        val now = current.zones.associateBy { it.zone }
        for (zone in basis.zones) {
            val hr = zone.hr ?: continue
            val newHr = now[zone.zone]?.hr ?: continue
            hr.from?.let { from -> newHr.from?.let { putIfAbsent(from, it) } }
            hr.to?.let { to -> newHr.to?.let { putIfAbsent(to, it) } }
        }
    }

    /** Zonen for et trin eller en workout med [pace] og [hr] i de zoner, den importerede training plan er lavet efter. */
    fun zoneOf(pace: String?, hr: String?): ZoneName? = zoneOf(pace, hr, basis.zones)

    /** [workout] med pace og HR fra de nuværende zoner, også i trinene, og zonen på hvert trin. */
    fun recalculate(workout: Workout): Workout {
        val texts = Substitutions()
        val steps = workout.steps.map { step(it, texts) }
        val (pace, hr) = if (zoneOf(workout.pace, workout.hr) != null) {
            pace(workout.pace).also { texts.put(workout.pace, it) } to hr(workout.hr).also { texts.put(workout.hr, it) }
        } else {
            workout.pace to workout.hr
        }
        val splits = workout.splits?.let { splits ->
            splits.copy(rows = splits.rows.map { row -> row.copy(time = splitTime(row).also { texts.put(row.time, it) }) })
        }
        return workout.copy(
            pace = pace,
            hr = hr,
            summary = texts.apply(workout.summary),
            targetTime = workout.targetTime?.let(texts::apply),
            splits = splits?.let { it.copy(label = texts.apply(it.label)) },
            garminNote = workout.garminNote?.let(texts::apply),
            steps = steps.map { notes(it, texts) },
        )
    }

    private fun step(step: Step, texts: Substitutions): Step {
        if (step.steps != null) return step.copy(steps = step.steps.map { step(it, texts) })
        val zone = zoneOf(step.pace, step.hr) ?: return step.copy(zone = null)
        val pace = step.pace?.let { old -> pace(old).also { texts.put(old, it) } }
        val hr = step.hr?.let { old -> hr(old).also { texts.put(old, it) } }
        return step.copy(zone = zone.name, pace = pace, hr = hr)
    }

    private fun notes(step: Step, texts: Substitutions): Step =
        step.copy(note = step.note?.let(texts::apply), steps = step.steps?.map { notes(it, texts) })

    /** Hver pace i teksten flyttes lige så meget som LT pace. */
    private fun pace(text: String): String =
        if (paceDelta == 0) text else PACE.replace(text) { formatTime(seconds(it) + paceDelta) }

    private fun hr(text: String): String = HR_NUMBER.replace(text) { match ->
        val beats = match.value.toInt()
        if (beats < MIN_HR) match.value else newHr(beats).toString()
    }

    private fun newHr(beats: Int): Int = when (beats) {
        basis.maxHr -> current.maxHr
        in hrBoundaries -> hrBoundaries.getValue(beats)
        else -> BigDecimal(beats).multiply(BigDecimal(current.ltHr)).divide(BigDecimal(basis.ltHr), 0, RoundingMode.HALF_UP).intValueExact()
    }

    /** En split-tid flyttes med LT pace gange splittens distance, rundet til hele sekunder. */
    private fun splitTime(row: Split): String {
        val km = SPLIT_DISTANCE.matchEntire(row.distance.trim())?.let { m ->
            BigDecimal(m.groupValues[1].replace(',', '.')).let { if (m.groupValues[2] == "m") it.movePointLeft(3) else it }
        } ?: return row.time
        val time = TIME.matchEntire(row.time.trim()) ?: return row.time
        val shift = BigDecimal(paceDelta).multiply(km).setScale(0, RoundingMode.HALF_UP).intValueExact()
        return formatTime(timeSeconds(time) + shift, hours = time.groupValues[3].isNotEmpty())
    }

    /**
     * Gamle tekster → nye (pace, HR og split-tider). En tekst, der ville få to forskellige nye værdier, erstattes ikke.
     * Kun hele tekster erstattes, ikke tal inde i andre tal.
     */
    private class Substitutions {
        private val values = linkedMapOf<String, String>()
        private val conflicts = mutableSetOf<String>()

        fun put(old: String, new: String) {
            if (old == new || old.isBlank()) return
            val existing = values.putIfAbsent(old, new)
            if (existing != null && existing != new) conflicts += old
        }

        fun apply(text: String): String {
            val keys = values.keys.filter { it !in conflicts }.sortedByDescending { it.length }
            if (keys.isEmpty()) return text
            val pattern = Regex("(?<![\\d:])(?:" + keys.joinToString("|") { Regex.escape(it) } + ")(?![\\d:])")
            return pattern.replace(text) { values.getValue(it.value) }
        }
    }

    companion object {
        /** En pace eller tid som m:ss, der ikke er en del af et større tal. */
        private val PACE = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])""")

        /** Et pulstal: 2–3 cifre, der ikke er en del af en tid, en decimal, en procent eller en varighed (20″, 2′). */
        private val HR_NUMBER = Regex("""(?<![\d:.,])\d{2,3}(?![\d:.,″′%])""")

        private val HR_RANGE = Regex("""(\d{2,3})\s*[–-]\s*(\d{2,3})""")
        private val HR_BELOW = Regex("""<\s*(\d{2,3})""")
        private val HR_ABOVE = Regex(""">\s*(\d{2,3})""")
        private val SPLIT_DISTANCE = Regex("""(\d+(?:[.,]\d+)?)\s*(m|km)""")
        private val TIME = Regex("""(\d+):(\d{2})(?::(\d{2}))?""")

        /** Tal under 40 er ikke puls (f.eks. "på 30″" eller "Z4"). */
        private const val MIN_HR = 40

        /**
         * Zonen, hvor midten af trinets pace ligger i præcis én zone med pace; ellers zonen, hvor midten af trinets puls
         * ligger i præcis én zone med puls; ellers null.
         */
        fun zoneOf(pace: String?, hr: String?, zones: List<Zone>): ZoneName? =
            pace?.let(::paceMidpoint)?.let { m -> zones.filter { it.pace?.contains(m) == true }.singleOrNull()?.zone }
                ?: hr?.let(::hrMidpoint)?.let { m -> zones.filter { it.hr?.contains(m) == true }.singleOrNull()?.zone }

        /** Midten af en pace i sekunder pr. km: "4:34–4:39" → 276,5, "4:39" → 279, "<4:14 – næsten maks" → 253. */
        private fun paceMidpoint(text: String): Double? {
            val values = PACE.findAll(text).map(::seconds).toList()
            if (values.isEmpty()) return null
            return when {
                text.trimStart().startsWith("<") -> values[0] - 1.0
                text.trimStart().startsWith(">") -> values[0] + 1.0
                values.size == 1 -> values[0].toDouble()
                else -> (values[0] + values[1]) / 2.0
            }
        }

        /** Midten af en puls: "159–164" → 161,5, "<130" → 129, ">169" → 170. Tekst uden et pulsinterval giver null. */
        private fun hrMidpoint(text: String): Double? =
            HR_RANGE.find(text)?.let { (it.groupValues[1].toInt() + it.groupValues[2].toInt()) / 2.0 }
                ?: HR_BELOW.find(text)?.let { it.groupValues[1].toInt() - 1.0 }
                ?: HR_ABOVE.find(text)?.let { it.groupValues[1].toInt() + 1.0 }

        private fun PaceRange.contains(seconds: Double) = (fastest == null || seconds >= fastest) && (slowest == null || seconds <= slowest)

        private fun HrRange.contains(beats: Double) = (from == null || beats >= from) && (to == null || beats <= to)

        private fun seconds(match: MatchResult): Int = match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()

        private fun timeSeconds(match: MatchResult): Int {
            val (a, b, c) = match.destructured
            return if (c.isEmpty()) a.toInt() * 60 + b.toInt() else a.toInt() * 3600 + b.toInt() * 60 + c.toInt()
        }

        private fun formatTime(seconds: Int, hours: Boolean = false): String {
            val s = maxOf(seconds, 1)
            return if (hours) {
                "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
            } else {
                "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
            }
        }
    }
}
