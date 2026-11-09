package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.roundToInt

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * A level: the zone, pace and heart rate a step is run at. [paceMid] is the middle of the pace in seconds per km and is
 * used to calculate the step's time and distance.
 */
data class Level(val zone: ZoneName?, val pace: String, val paceMid: Double, val hr: String)

/**
 * The levels from the athlete's current zones (Feature-002; Athlete-zones.md). The definition files give every level
 * relative to LT pace and LT HR, so pace and heart rate always come from current form, never from goal pace (K-10).
 */
class Levels(private val zones: ZoneValues) {

    val ltHr: Int get() = zones.ltHr
    val ltPace: Int get() = zones.ltPace

    private fun hr(zone: ZoneName): HrRange = checkNotNull(zones.zones.first { it.zone == zone }.hr)

    private fun hrText(range: HrRange): String = when {
        range.from == null -> "<${checkNotNull(range.to) + 1}"
        range.to == null -> ">${range.from - 1}"
        else -> "${range.from}–${range.to}"
    }

    /** A pace from LT pace + [from] to LT pace + [to] seconds. */
    private fun pace(from: Int, to: Int) = "${time(ltPace + from)}–${time(ltPace + to)}"

    private fun mid(from: Int, to: Int) = ltPace + (from + to) / 2.0

    /** Easy/long: warm-up, easy runs and long run (LT pace + 1:00 to + 1:30). */
    val easy get() = Level(ZoneName.EASY_LONG, pace(60, 90), mid(60, 90), hrText(hr(ZoneName.EASY_LONG)))

    /** The recovery zone: cool-down and recovery runs. */
    val recovery get() = Level(ZoneName.RECOVERY, pace(105, 135), mid(105, 135), hrText(hr(ZoneName.RECOVERY)))

    /** Jog recoveries in the recovery zone. */
    val jog get() = Level(ZoneName.RECOVERY, pace(120, 150), mid(120, 150), hrText(hr(ZoneName.RECOVERY)))

    /** Walking or standing rest between blocks. */
    val walk get() = Level(ZoneName.RECOVERY, "Walk/stand", ltPace + 300.0, hrText(hr(ZoneName.RECOVERY)))

    /** Walking or an easy jog after a stride. */
    val walkOrJog get() = Level(ZoneName.RECOVERY, "Walk/easy jog", ltPace + 200.0, hrText(hr(ZoneName.RECOVERY)))

    val subThreshold get() = Level(ZoneName.SUB_THRESHOLD, pace(5, 10), mid(5, 10), hrText(hr(ZoneName.SUB_THRESHOLD)))

    val threshold get() = Level(ZoneName.THRESHOLD, pace(-5, 5), mid(-5, 5), hrText(hr(ZoneName.THRESHOLD)))

    /** Short threshold reps (2′): LT pace − 10–15″. The heart rate does not reach LT HR in 2′. */
    val shortPieces get() = Level(ZoneName.SHORT_THRESHOLD_PIECES, pace(-15, -10), mid(-15, -10), "Does not reach LT HR in 2′")

    /** Tempo: sub-threshold pace and heart rate from sub-threshold up to just below LT HR (Training-Tempo.md). */
    val tempo get() = subThreshold.copy(hr = "${hr(ZoneName.SUB_THRESHOLD).from}–${ltHr - 1} (Z4, below $ltHr)")

    /** 400 m at sub-threshold: one pace (LT pace + 10″) that every rep is run at. */
    val subThreshold400 get() = Level(ZoneName.SUB_THRESHOLD, time(ltPace + 10), ltPace + 10.0, "${hrText(hr(ZoneName.SUB_THRESHOLD))} (Z4, below $ltHr)")

    /** 400 m at threshold: LT pace. */
    val threshold400 get() = Level(ZoneName.THRESHOLD, time(ltPace), ltPace.toDouble(), "${hrText(hr(ZoneName.THRESHOLD))} (Z4, up to $ltHr)")

    /** Stride: fast and relaxed, not a sprint (LT pace − 30–45″). */
    val stride get() = Level(null, "Fast and relaxed (~${pace(-44, -29)})", mid(-44, -29), "Not controlled – rises briefly")

    /** 10-20-30: 30″ easy jog, 20″ moderate (typically LT pace + 20–45″) and 10″ near-maximal sprint. */
    val jog30 get() = jog.copy(zone = null, hr = "Not controlled in 30″")
    val moderate20 get() = Level(null, pace(21, 46), mid(21, 46), "Not controlled in 20″")
    val sprint10 get() = Level(ZoneName.OVER_LT2, "<${time(ltPace - 15)} – near max", ltPace - 40.0, "Above LT HR (>$ltHr)")

    /** Race pace: the predicted time for [km] from LT pace (VDOT, Feature-006) spread evenly. */
    fun race(km: Double, hr: String): Level {
        val pace = Vdot.predictedTime(ltPace, km) / km
        return Level(null, "~${time(pace.roundToInt())}", pace, hr)
    }

    fun predictedTime(km: Double): Int = Vdot.predictedTime(ltPace, km)

    companion object {
        fun time(seconds: Int): String {
            val s = maxOf(seconds, 1)
            return if (s >= 3600) {
                "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
            } else {
                "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
            }
        }
    }
}

/** A step in a workout before it becomes an activity step: duration as time ([seconds]) or distance ([meters]). */
private data class Part(
    val kind: StepKind,
    val level: Level,
    val note: String,
    val target: StepTarget,
    val seconds: Int? = null,
    val meters: Int? = null,
) {
    fun seconds(): Double = seconds?.toDouble() ?: (checkNotNull(meters) / 1000.0 * level.paceMid)
    fun km(): Double = meters?.let { it / 1000.0 } ?: (checkNotNull(seconds) / level.paceMid)
    fun duration(): String = seconds?.let(Levels::time) ?: distance(checkNotNull(meters))

    private fun distance(meters: Int): String =
        if (meters >= 1000 && meters % 100 == 0) "${BigDecimal(meters).movePointLeft(3).stripTrailingZeros().toPlainString()} km" else "$meters m"
}

/** A repeat of [parts] [times] times. */
private data class Repeat(val times: Int, val parts: List<Part>, val note: String)

/**
 * The workout catalogue: each workout is built from its definition file (Training-*.md) and variant (Plan-rules.md,
 * sections 6 and 7) with pace and heart rate from the athlete's zones ([levels]). [planId] is used for the workout's fixed ID.
 */
class Sessions(private val planId: String, private val levels: Levels) {

    private val ltHr get() = levels.ltHr

    /** The wrapping in R-60: 15 min warm-up in the easy/long zone. */
    private fun warmUp(minutes: Int = 15) = Part(StepKind.WARM_UP, levels.easy, "Easy start", StepTarget.HR, seconds = minutes * 60)

    /** The wrapping in R-60: cool-down in the recovery zone (10 min after quality workouts, 15 min after tests and races). */
    private fun coolDown(minutes: Int) = Part(StepKind.COOL_DOWN, levels.recovery, "Easy – recovery zone", StepTarget.HR, seconds = minutes * 60)

    private fun strides(count: Int) = Repeat(
        count,
        listOf(
            Part(StepKind.RUN, levels.stride, "Stride – fast and relaxed, not a sprint", StepTarget.NONE, seconds = 20),
            Part(StepKind.RECOVERY, levels.walkOrJog, "", StepTarget.NONE, seconds = 60),
        ),
        "Strides",
    )

    // --- Speed: Training-10-20-30.md -------------------------------------------------------------------------------

    fun tenTwentyThirty(week: Int, day: Int, blocks: Int): Workout {
        val items = buildList<Any> {
            add(warmUp())
            for (block in 1..blocks) {
                if (block > 1) add(Part(StepKind.REST, levels.walk, "Walk or standing rest", StepTarget.NONE, seconds = 120))
                add(
                    Repeat(
                        5,
                        listOf(
                            Part(StepKind.RECOVERY, levels.jog30, "Easy jog (≈30 %)", StepTarget.PACE, seconds = 30),
                            Part(StepKind.RUN, levels.moderate20, "Moderate (≈60 %)", StepTarget.PACE, seconds = 20),
                            Part(StepKind.RUN, levels.sprint10, "Near-maximal sprint", StepTarget.NONE, seconds = 10),
                        ),
                        "Block $block",
                    ),
                )
            }
            add(coolDown(10))
        }
        return workout(
            week, day, WorkoutType.SPEED, "Training-10-20-30.md", "$blocks blocks",
            title = "$blocks × 10-20-30",
            level = null,
            purpose = "Raise VO2max and running economy with short, hard intensity above LT2 – speed and neuromuscular recruitment without the load of long intervals.",
            summary = "WU + $blocks×10-20-30 (20″ @${levels.moderate20.pace}), HR up to $ltHr, 2′ walk + CD",
            pace = levels.moderate20.pace,
            hr = "Up to $ltHr",
            rules = listOf(
                "The order is 30 → 20 → 10, so the sprint starts from speed.",
                "The 10″ is run by feel – GPS pace is unreliable over 10″.",
                "HR may approach LT HR ($ltHr) in the last block.",
            ),
            items = items,
        )
    }

    // --- Threshold: Training-Pyramid.md and Training-20x400.md; Tempo: Training-Tempo.md -----------------------------

    /** The pyramid's variants: the reps in minutes and the jog recovery in seconds. */
    enum class Pyramid(val label: String, val pieces: List<Int>, val jogSeconds: Int) {
        P24642("2-4-6-4-2", listOf(2, 4, 6, 4, 2), 90),
        P25852("2-5-8-5-2", listOf(2, 5, 8, 5, 2), 60),
        P2552("2-5-5-2", listOf(2, 5, 5, 2), 90),
        P333("3×3′, 2′ jog", listOf(3, 3, 3), 120),
    }

    /**
     * A pyramid. [threshold] is true: the long reps are run at threshold; otherwise at sub-threshold (Training-Pyramid.md,
     * Dosing: above ~10 % the 5′ and 8′ reps are run as sub-threshold). The 2′ reps are short threshold reps; in the race
     * week's variant (3 × 3′) every rep is threshold.
     */
    fun pyramid(week: Int, day: Int, variant: Pyramid, threshold: Boolean): Workout {
        val main = if (threshold || variant == Pyramid.P333) levels.threshold else levels.subThreshold
        val raceWeek = variant == Pyramid.P333
        val items = buildList<Any> {
            add(warmUp())
            variant.pieces.forEachIndexed { i, minutes ->
                if (i > 0) add(Part(StepKind.RECOVERY, levels.jog, "Easy jog without stopping", StepTarget.NONE, seconds = variant.jogSeconds))
                val short = minutes == 2 && !raceWeek
                add(
                    Part(
                        StepKind.RUN,
                        if (short) levels.shortPieces else main,
                        if (short) "Short rep – faster than the long ones" else "Even pace",
                        StepTarget.PACE,
                        seconds = minutes * 60,
                    ),
                )
            }
            add(coolDown(10))
        }
        val jog = if (variant.jogSeconds < 120) "${variant.jogSeconds}″ jog" else "${variant.jogSeconds / 60}′ jog"
        return workout(
            week, day, WorkoutType.THRESHOLD, "Training-Pyramid.md", variant.label,
            title = if (raceWeek) "Threshold 3 × 3′" else "Pyramid ${variant.label}",
            level = if (main == levels.threshold) "Threshold" else "Sub-threshold",
            purpose = if (raceWeek) {
                "Maintaining threshold in the race week – not a stimulus."
            } else {
                "Raise LT2 and speed endurance. Controlled hard: able to talk in short sentences, never run to exhaustion."
            },
            summary = if (raceWeek) {
                "WU + 3×3′ @${main.pace}, HR ${main.hr}, $jog + CD"
            } else {
                "WU + ${variant.label} min @${main.pace} (2′ @${levels.shortPieces.pace}), HR ${main.hr}, $jog + CD"
            },
            pace = main.pace,
            hr = main.hr,
            rules = listOf(
                "Pace controls, HR checks.",
                "HR may reach $ltHr at most at the end of the longest rep – if it reaches $ltHr early, slow down by 5″/km for the rest of the workout.",
                "Heat, strong wind or a hilly route: run by HR, not pace.",
            ),
            items = items,
        )
    }

    /** The tempo's variants: the work in minutes. */
    enum class Tempo(val label: String, val pieces: List<Int>) {
        T15("15 min", listOf(15)),
        T20("20 min", listOf(20)),
        T2X12("2 × 12 min, 2′ jog", listOf(12, 12)),
        T10("10 min", listOf(10)),
    }

    fun tempo(week: Int, day: Int, variant: Tempo): Workout {
        val level = levels.tempo
        val items = buildList<Any> {
            add(warmUp())
            variant.pieces.forEachIndexed { i, minutes ->
                if (i > 0) add(Part(StepKind.RECOVERY, levels.jog, "Easy jog without stopping", StepTarget.NONE, seconds = 120))
                add(Part(StepKind.RUN, level, "Even pace – first km no faster than planned", StepTarget.PACE, seconds = minutes * 60))
            }
            add(coolDown(10))
        }
        val work = if (variant.pieces.size == 1) "${variant.pieces[0]} min" else "${variant.pieces.size}×${variant.pieces[0]} min, 2′ jog"
        return workout(
            week, day, WorkoutType.TEMPO, "Training-Tempo.md", variant.label,
            title = "Tempo ${variant.label.substringBefore(",")}",
            level = "Tempo",
            purpose = "Raise LT2 and the ability to hold a high, controlled pace continuously without breaks.",
            summary = "WU + $work @${level.pace}, HR ${level.hr.substringBefore(" (")} + CD",
            pace = level.pace,
            hr = level.hr.substringBefore(" ("),
            rules = listOf(
                "Pace controls, HR checks.",
                "HR must stay in Z4 below $ltHr; if it reaches $ltHr, slow down by 5″/km for the rest of the workout.",
                "If the planned pace cannot be held in the last minutes → end the tempo part and run the cool-down.",
                "Heat, strong wind or a hilly route: run by HR, not pace.",
            ),
            items = items,
        )
    }

    /** 20 × 400 m in the variant with [count] reps. [threshold] is true: the reps are run at LT pace; otherwise sub-threshold. */
    fun fourHundreds(week: Int, day: Int, count: Int, threshold: Boolean): Workout {
        val level = if (threshold) levels.threshold400 else levels.subThreshold400
        val items = listOf(
            warmUp(),
            Repeat(
                count,
                listOf(
                    Part(StepKind.RUN, level, "Same pace on every rep", StepTarget.PACE, meters = 400),
                    Part(StepKind.RECOVERY, levels.jog, "Easy jog without stopping", StepTarget.NONE, meters = 200),
                ),
                "$count × 400 m",
            ),
            coolDown(10),
        )
        return workout(
            week, day, WorkoutType.THRESHOLD, "Training-20x400.md", "$count × (400 m + 200 m jog)",
            title = "$count × 400 m",
            level = if (threshold) "Threshold" else "Sub-threshold",
            purpose = "Raise LT2 and speed endurance through many short reps just below LT – a lot of threshold work with low mechanical load per rep.",
            summary = "WU + $count×(400 m @${level.pace} + 200 m jog), HR ${level.hr.substringBefore(" (")} + CD",
            pace = level.pace,
            hr = level.hr.substringBefore(" ("),
            rules = listOf(
                "Pace controls, HR checks.",
                "HR must stay in Z4 below $ltHr; if it reaches $ltHr, slow down by 5″/km for the rest of the workout.",
                "If the planned pace cannot be held on the last reps → stop the workout and note how many were completed.",
            ),
            items = items,
        )
    }

    // --- Long run, Easy and Recovery: Training-LongRun.md, Training-EasyRun.md and Training-Recovery.md --------------

    fun longRun(week: Int, day: Int, km: Int, short: Boolean): Workout {
        val easy = levels.easy
        val upper = easy.hr.substringAfter("–")
        return workout(
            week, day, WorkoutType.LONG_RUN, "Training-LongRun.md", if (short) "Short" else "Standard",
            title = "Long run $km km",
            level = null,
            purpose = "Aerobic base below LT1 – capillarisation, fat burning and gradually building time on feet.",
            summary = "$km km @${easy.pace}, HR ${easy.hr} + 4×20″ strides",
            pace = easy.pace,
            hr = easy.hr,
            rules = listOf(
                "HR controls, not pace. Above $upper for longer periods is the grey zone – slow down.",
                "Heat, strong wind or a hilly route: run by HR, not pace.",
                "Strides should feel light and fast – not exhausting.",
            ),
            items = listOf(
                Part(StepKind.RUN, easy, "HR controls – above $upper for a longer time: slow down", StepTarget.HR, meters = km * 1000),
                strides(4),
            ),
        )
    }

    fun easyRun(week: Int, day: Int, km: Int, short: Boolean): Workout {
        val easy = levels.easy
        val strides = if (short) 4 else 6
        return workout(
            week, day, WorkoutType.EASY, "Training-EasyRun.md", if (short) "Short" else "Standard",
            title = "Easy $km km",
            level = null,
            purpose = "Easy aerobic volume below LT1 – recovery and base between the quality workouts.",
            summary = "$km km @${easy.pace}, HR ${easy.hr} + $strides×20″ strides",
            pace = easy.pace,
            hr = easy.hr,
            rules = listOf(
                "HR controls, not pace; if it feels easy, do not run faster.",
                "Heat, strong wind or a hilly route: run by HR, not pace.",
            ),
            items = listOf(Part(StepKind.RUN, easy, "HR controls", StepTarget.HR, meters = km * 1000), strides(strides)),
        )
    }

    /**
     * An optional recovery run: Training-Recovery.md (variant "Short recovery run") on a recovery day, and as the
     * secondary session on a day with a main workout (a secondary session is always a recovery run).
     */
    fun recoveryRun(week: Int, day: Int): Workout {
        val level = levels.recovery
        return workout(
            week, day, WorkoutType.RECOVERY,
            "Training-Recovery.md",
            "Short recovery run",
            title = "Recovery (optional)",
            level = null,
            purpose = "Optional extra aerobic volume in the recovery zone.",
            summary = "15 min @${level.pace}, HR ${level.hr}",
            pace = level.pace,
            hr = level.hr,
            rules = listOf("The first thing to cut when fatigued."),
            items = listOf(Part(StepKind.RUN, level, "HR controls", StepTarget.HR, seconds = 15 * 60)),
        )
    }

    // --- Test races and goal races: Training-Race.md --------------------------------------------------------------------

    /**
     * A race over [km] (test race or goal race), built from Training-Race.md with the variant for its distance [group]
     * (R-70, R-73). A distance in km is run over the entered km; warm-up, strides, HR and control follow the group.
     */
    fun race(week: Int, day: Int, km: Double, name: String, goal: Boolean, group: GoalDistance): Workout {
        val hr = when (group) {
            GoalDistance.ONE_MILE, GoalDistance.FIVE_KM -> "Not controlled"
            GoalDistance.TEN_KM -> "Around LT HR ($ltHr) – check"
            GoalDistance.HALF_MARATHON -> "Slightly below LT HR ($ltHr) – check"
            GoalDistance.MARATHON -> "Grey zone (steady) or below – check"
            else -> "Easy/long zone, at most the LT1 ceiling – controls"
        }
        val race = levels.race(km, hr)
        val variant = when (group) {
            GoalDistance.ONE_MILE -> "Mile"
            GoalDistance.FIVE_KM -> "5 km"
            GoalDistance.TEN_KM -> "10 km"
            GoalDistance.HALF_MARATHON -> "Half marathon"
            GoalDistance.MARATHON -> "Marathon"
            else -> "Ultra"
        }
        val control = when (group) {
            GoalDistance.ONE_MILE -> "Pace controls the start (splits per 400 m), then feel; HR is not used for control. The last 400 m may be the fastest."
            GoalDistance.FIVE_KM -> "Pace controls the first 3 km, then feel; HR is not used for control."
            GoalDistance.TEN_KM -> "Pace controls the first half, then feel; HR is around LT HR and only a check."
            GoalDistance.HALF_MARATHON -> "Pace controls, HR checks: if HR reaches LT HR before the last 5 km, reduce the pace."
            GoalDistance.MARATHON -> "Pace controls, HR checks: if HR reaches LT HR before the last 7 km, reduce the pace. Take carbohydrate regularly from the start."
            else -> "HR and effort control, not pace: stay in the easy/long zone, at most the LT1 ceiling for the first half, and walk the climbs. Take carbohydrate, fluid and salt regularly from the start."
        }
        val first = if (group == GoalDistance.ONE_MILE) "400 m" else "km"
        val predicted = Levels.time(levels.predictedTime(km))
        val (warmUp, strides) = when (group) {
            GoalDistance.HALF_MARATHON -> 10 to 2
            GoalDistance.MARATHON -> 8 to 0
            GoalDistance.ULTRA -> 5 to 0
            else -> 15 to 4
        }
        val meters = if (group == GoalDistance.ONE_MILE && km < 2) 1609 else (km * 1000).roundToInt()
        return workout(
            week, day, if (goal) WorkoutType.RACE else WorkoutType.TEST_RACE, "Training-Race.md", variant,
            title = if (goal) "Goal race: $name" else "Test race: $name",
            level = "Race",
            purpose = if (goal) {
                "Run as fast as possible over the distance and measure the effect of the plan."
            } else {
                "Measure current form and serve as race-specific training during the plan."
            },
            summary = "WU${if (strides > 0) " + $strides×20″ strides" else ""} + $name @${race.pace} (~$predicted), HR ${hr.replaceFirstChar { it.lowercaseChar() }} + CD",
            pace = race.pace,
            hr = hr,
            rules = listOf(
                "Do not run the first $first faster than the expected race pace.",
                control,
                "Heat, strong wind or a hilly route: adjust the expected time instead of forcing the pace.",
                "Stop if tendons or joints hurt – a race is not worth an injury.",
            ),
            items = listOfNotNull(
                warmUp(warmUp),
                if (strides > 0) strides(strides) else null,
                Part(StepKind.RUN, race, "Evenly paced – first $first no faster than planned", StepTarget.NONE, meters = meters),
                coolDown(if (group == GoalDistance.MARATHON || group == GoalDistance.ULTRA) 10 else 15),
            ),
            targetTime = "~$predicted",
        )
    }

    // --- Workout ----------------------------------------------------------------------------------------------------

    private fun workout(
        week: Int,
        day: Int,
        type: WorkoutType,
        definition: String,
        variant: String,
        title: String,
        level: String?,
        purpose: String,
        summary: String,
        pace: String,
        hr: String,
        rules: List<String>,
        items: List<Any>,
        targetTime: String? = null,
    ): Workout {
        val parts = items.flatMap { item ->
            when (item) {
                is Part -> listOf(item)
                is Repeat -> List(item.times) { item.parts }.flatten()
                else -> error("Unknown step: $item")
            }
        }
        val km = parts.sumOf { it.km() }
        val minutes = parts.sumOf { it.seconds() } / 60
        var number = 0
        val steps = items.map { item ->
            when (item) {
                is Part -> step(item).copy(number = ++number)
                is Repeat -> Step(number = ++number, repeat = item.times, note = item.note, steps = item.parts.map(::step))
                else -> error("Unknown step: $item")
            }
        }
        val id = UUID.nameUUIDFromBytes("$planId/$week/$day/$type/$title".toByteArray(StandardCharsets.UTF_8)).toString()
        val race = type == WorkoutType.RACE || type == WorkoutType.TEST_RACE
        return Workout(
            id = id,
            week = week,
            day = day,
            type = type,
            title = title,
            level = level,
            purpose = purpose,
            summary = summary,
            totalTime = if (race) null else minutes.roundToInt(),
            targetTime = targetTime,
            distance = BigDecimal(km).setScale(1, RoundingMode.HALF_UP),
            pace = pace,
            hr = hr,
            controlRules = rules,
            steps = steps,
            definition = definition,
            variant = variant,
        )
    }

    private fun step(part: Part) = Step(
        kind = part.kind,
        duration = part.duration(),
        zone = part.level.zone?.name,
        target = part.target,
        pace = part.level.pace,
        hr = part.level.hr,
        note = part.note.ifBlank { null },
    )
}
