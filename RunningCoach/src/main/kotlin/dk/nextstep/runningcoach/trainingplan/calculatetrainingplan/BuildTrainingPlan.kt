package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToInt

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/** The primary goal the plan is built towards: distance, km (null for "Run longer") and date. */
data class PlanGoal(val distance: GoalDistance, val km: Double?, val date: LocalDate) {
    val race: Boolean get() = distance != GoalDistance.RUN_LONGER && km != null

    /** The name in titles and labels, e.g. "5 km" or "12,5 km". */
    val name: String
        get() = if (distance == GoalDistance.DISTANCE_IN_KM) {
            "${BigDecimal(checkNotNull(km)).stripTrailingZeros().toPlainString()} km"
        } else {
            distance.label
        }
}

/**
 * CMD-02 "Plan blocks and weeks" and CMD-01 "Calculate workouts" built from scratch following Plan-rules.md (sections
 * 1–8 and 11): blocks and weeks ([PlanWeeks]), the days of the week, test races and goal races with recovery, volume
 * spread over the days, choice of workouts and variants ([Sessions]) and repairs following R-96. [repairs] and [notes]
 * are included in the quality report.
 */
class BuildTrainingPlan(
    private val planId: String,
    private val start: LocalDate,
    private val goal: PlanGoal,
    private val testRaces: List<TestRace>,
    private val days: List<AvailableDay>,
    private val startKm: Int,
    private val zones: ZoneValues,
) {

    val repairs = mutableListOf<String>()
    val notes = mutableListOf<String>()

    private val levels = Levels(zones)
    private val sessions = Sessions(planId, levels)

    /** A race on a day: test race or goal race. */
    private data class Race(val distance: GoalDistance, val km: Double, val name: String, val goal: Boolean)

    /** A day in the plan: the day's focus (null = rest), whether the day has a secondary workout, and a race, if any. */
    private data class Slot(var focus: TrainingFocus?, var secondary: Boolean, var race: Race? = null)

    fun build(): TrainingPlan {
        val weekCount = (ChronoUnit.DAYS.between(start, goal.date).toInt() / 7 + 1).coerceAtLeast(1)
        val planned = PlanWeeks.plan(weekCount, goal.distance, startKm)
        val slots = slots(planned)
        placeRaces(planned, slots)
        separateQuality(slots)

        val workouts = mutableListOf<Workout>()
        var previousLong: Int? = null
        // Weekly volume for the weeks that count as a reference in K-03 (not deload or race week).
        val references = mutableMapOf<Int, Double>()
        for (week in planned.weeks) {
            val weekSlots = slots.subList((week.number - 1) * 7, week.number * 7)
            // R-21 and K-03: weekly volume is at most P-10 above the largest of the 4 preceding weeks (deload and race
            // weeks do not count); 1 km is allowed for rounding.
            val reference = (week.number - 4 until week.number).mapNotNull { references[it] }.maxOrNull()
                ?.takeIf { weekSlots.none { it.race != null } }
            val allowed = reference?.let { floor(it * (1 + PlanRules.MAX_WEEKLY_INCREASE) + 1.0).toInt() }
            val target = if (allowed != null && allowed < week.targetKm) week.copy(targetKm = allowed) else week
            var (weekWorkouts, long) = week(target, weekSlots, previousLong)
            // R-96 for K-03: if the week is still too big (quality workouts and the smallest easy workouts take up more
            // than the target), easy days are removed (Sunday first), and finally the latest quality workout becomes an
            // easy run.
            var attempts = 0
            while (allowed != null && volume(weekWorkouts).toDouble() > allowed && attempts++ < 7) {
                val easy = weekSlots.indices.lastOrNull { weekSlots[it].focus == TrainingFocus.EASY_RUN }
                val quality = weekSlots.indices.lastOrNull { weekSlots[it].race == null && weekSlots[it].focus?.quality == true }
                when {
                    easy != null -> {
                        weekSlots[easy].focus = null
                        repairs += "Week ${week.number}, ${DAY_NAMES[easy]}: the easy run was removed, so weekly volume increases by at most ${(PlanRules.MAX_WEEKLY_INCREASE * 100).roundToInt()} % (K-03, R-96 step 2/4)."
                    }
                    quality != null -> {
                        weekSlots[quality].focus = TrainingFocus.EASY_RUN
                        repairs += "Week ${week.number}, ${DAY_NAMES[quality]}: the quality workout became an easy run, so weekly volume increases by at most ${(PlanRules.MAX_WEEKLY_INCREASE * 100).roundToInt()} % (K-03, R-96 step 6)."
                    }
                    else -> break
                }
                val rebuilt = week(target, weekSlots, previousLong)
                weekWorkouts = rebuilt.first
                long = rebuilt.second
            }
            workouts += weekWorkouts
            if (long != null && week.role != WeekRole.DELOAD) previousLong = long
            if (week.role != WeekRole.DELOAD && week.role != WeekRole.RACE_WEEK && weekSlots.none { it.race != null }) {
                references[week.number] = volume(weekWorkouts).toDouble()
            }
        }
        val weeks = planned.weeks.map { week ->
            val inWeek = workouts.filter { it.week == week.number }
            val tests = inWeek.filter { it.type == WorkoutType.TEST_RACE }.map { it.title }
            Week(
                number = week.number,
                block = week.block,
                volume = volume(inWeek),
                deload = week.role == WeekRole.DELOAD,
                race = week.role == WeekRole.RACE_WEEK,
                label = when {
                    tests.isNotEmpty() -> tests.joinToString(" · ")
                    week.role == WeekRole.RACE_WEEK -> "Race week – ${goal.name}"
                    week.role == WeekRole.DELOAD -> "Deload"
                    else -> null
                },
                phase = week.phase,
                role = week.role,
            )
        }
        return TrainingPlan(
            id = planId,
            primaryGoal = PrimaryGoal(goal.distance, goal.km?.takeIf { goal.distance == GoalDistance.DISTANCE_IN_KM }?.let(::BigDecimal), goal.date),
            start = start,
            blocks = planned.blocks,
            weeks = weeks,
            footnote = "When fatigued, cut morning runs first, then Sunday volume – quality workouts are protected. After each test " +
                "race a new LT is proposed, and paces are recalculated from the next week. Back off at early signs of overload: rising " +
                "heart rate at the same pace, poor sleep or sore tendons.",
            closingMessage = ClosingMessage(
                "Next step",
                "Record the result, approve the new LT, and set the next goal based on the training paradigm.",
            ),
            workouts = workouts.sortedWith(compareBy({ it.week }, { it.day }, { it.type == WorkoutType.MORNING_RUN })),
        )
    }

    /** R-30: each day has the focus the athlete has chosen. The race week's long run becomes an easy run (R-41, Rotation). */
    private fun slots(planned: PlannedWeeks): MutableList<Slot> {
        val byDay = days.associateBy { it.day.value - 1 }
        return planned.weeks.flatMap { week ->
            (0..6).map { day ->
                val available = byDay[day]
                var focus = available?.focus
                if (week.role == WeekRole.RACE_WEEK && focus == TrainingFocus.LONG_RUN) focus = TrainingFocus.EASY_RUN
                Slot(focus, available?.secondarySession == true)
            }
        }.toMutableList()
    }

    /**
     * R-32, R-33, R-71 and R-72: test races and goal races take the place of the day's quality workout (otherwise the
     * week's first quality workout is removed), the day before is easy, and the recovery after follows Training-Recovery.md.
     */
    private fun placeRaces(planned: PlannedWeeks, slots: MutableList<Slot>) {
        val races = buildList {
            for (test in testRaces) {
                val km = test.distance.km?.toDouble()
                if (km == null) {
                    notes += "The test race ${test.distance.label} ${test.date} has no distance and was not placed."
                    continue
                }
                add(test.date to Race(test.distance, km, test.distance.label, goal = false))
            }
            if (goal.race) add(goal.date to Race(goal.distance, checkNotNull(goal.km), goal.name, goal = true))
        }.sortedBy { it.first }

        for ((date, race) in races) {
            val index = ChronoUnit.DAYS.between(start, date).toInt()
            if (index !in slots.indices) {
                notes += "${if (race.goal) "The goal race" else "The test race"} ${race.name} ${date} is outside the plan and was not placed."
                continue
            }
            val week = planned.weeks[index / 7]
            if (!race.goal && week.role == WeekRole.DELOAD) {
                notes += "The test race ${race.name} ${date} is in a deload week (Training-Race.md: never in a deload week)."
            }
            val slot = slots[index]
            if (slot.focus?.quality != true) {
                // R-32: the week's first quality workout is removed.
                val monday = index - index % 7
                (monday until monday + 7).firstOrNull { it != index && slots[it].race == null && slots[it].focus?.quality == true }
                    ?.let { slots[it].focus = null }
            }
            slot.race = race
            slot.focus = null
            // R-33: the day before is easy: only an easy run or a morning run, otherwise rest.
            slots.getOrNull(index - 1)?.takeIf { it.race == null }?.let { before ->
                if (before.focus != TrainingFocus.EASY_RUN && before.focus != TrainingFocus.RECOVERY) before.focus = null
            }
            // R-71/R-72: recovery days first (the day after is rest), then easy runs instead of quality workouts.
            val recovery = recovery(race)
            for (day in 1..recovery.recoveryDays) {
                val after = slots.getOrNull(index + day) ?: break
                if (after.race != null) continue
                if (day == 1) {
                    after.focus = null
                    after.secondary = false
                } else if (after.focus != null) {
                    after.focus = TrainingFocus.RECOVERY
                    after.secondary = false
                }
            }
            for (day in recovery.recoveryDays + 1 until recovery.firstQualityDay) {
                val after = slots.getOrNull(index + day) ?: break
                if (after.race == null && after.focus?.quality == true) after.focus = TrainingFocus.EASY_RUN
            }
            // R-72 and K-11: the goal race is the plan's last workout; the days after are recovery (rest).
            if (race.goal) for (i in index + 1 until slots.size) slots[i].let { it.focus = null; it.secondary = false }
        }
    }

    /**
     * R-96, step 6, for K-01 and K-08: at most 2 quality workouts per week (races count; the latest become easy runs), and
     * a quality workout the day after a quality workout, a race or a long run, or a long run the day after a long run,
     * becomes an easy run. Races are never moved.
     */
    private fun separateQuality(slots: MutableList<Slot>) {
        fun quality(slot: Slot) = slot.race != null || slot.focus?.quality == true
        for (monday in slots.indices step 7) {
            val week = (monday until minOf(monday + 7, slots.size))
            var count = week.count { slots[it].race != null }
            for (i in week) {
                val slot = slots[i]
                if (slot.race == null && slot.focus?.quality == true && ++count > 2) {
                    slot.focus = TrainingFocus.EASY_RUN
                    repairs += "Week ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: the quality workout became an easy run, because a week has at most 2 quality workouts (K-01, R-96 step 6)."
                }
            }
        }
        for (i in 1 until slots.size) {
            val before = slots[i - 1]
            val slot = slots[i]
            if (slot.race != null) continue
            if (slot.focus?.quality == true && (quality(before) || before.focus == TrainingFocus.LONG_RUN)) {
                slot.focus = TrainingFocus.EASY_RUN
                repairs += "Week ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: the quality workout became an easy run, because the day before was hard (K-01/K-08, R-96 step 6)."
            } else if (slot.focus == TrainingFocus.LONG_RUN && before.focus == TrainingFocus.LONG_RUN) {
                slot.focus = TrainingFocus.EASY_RUN
                repairs += "Week ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: the long run became an easy run, because the day before was a long run (K-08, R-96 step 3)."
            }
        }
    }

    /**
     * The week's workouts: quality workouts and races first (R-40), then the long run (R-41) and finally the easy days,
     * which share the rest (R-42, R-44). Also returns the long run's distance.
     */
    private fun week(week: PlannedWeek, slots: List<Slot>, previousLong: Int?): Pair<List<Workout>, Int?> {
        val n = week.number
        val workouts = mutableListOf<Workout>()
        var thresholdIndex = 0
        slots.forEachIndexed { day, slot ->
            slot.race?.let { race ->
                workouts += if (race.distance == GoalDistance.ONE_MILE) sessions.mileTest(n, day, race.goal) else sessions.race(n, day, race.km, race.name, race.goal)
            }
            when (slot.focus) {
                TrainingFocus.SPEED -> workouts += sessions.tenTwentyThirty(n, day, tenTwentyThirtyBlocks(week))
                TrainingFocus.THRESHOLD_TEMPO -> workouts += thresholdTempo(week, day, thresholdIndex++)
                else -> Unit
            }
        }
        val fixedKm = workouts.sumOf { it.distance?.toDouble() ?: 0.0 }
        val longDays = slots.indices.filter { slots[it].focus == TrainingFocus.LONG_RUN }
        val easyDays = slots.indices.filter { slots[it].focus == TrainingFocus.EASY_RUN }.toMutableList()
        val shortLong = week.role == WeekRole.DELOAD || week.role == WeekRole.RUN_IN
        val shortEasy = week.role == WeekRole.DELOAD || week.role == WeekRole.RACE_WEEK
        // Strides and the recoveries between them count in weekly volume; they are added on top of the long run's and the easy runs' km.
        val longStrides = sessions.longRun(n, 0, 0, shortLong).distance?.toDouble() ?: 0.0
        val easyStrides = sessions.easyRun(n, 0, 0, shortEasy).distance?.toDouble() ?: 0.0
        fun easyBudget(long: Int?) = week.targetKm - fixedKm - longDays.size * ((long ?: 0) + longStrides) - easyDays.size * easyStrides

        var long = if (longDays.isEmpty()) null else longRunKm(week, previousLong)
        // R-44: if the rest is too small for each easy day to get at least P-21, easy days are removed first (Sunday first,
        // then the latest), and the long run is cut only when no easy days are left (the paradigm: Sunday volume before the
        // long run).
        while (easyDays.isNotEmpty() && easyBudget(long) < easyDays.size * PlanRules.MIN_EASY_KM) {
            val removed = easyDays.removeAt(easyDays.lastIndex)
            repairs += "Week $n, ${DAY_NAMES[removed]}: the easy run was removed, because the weekly volume leaves no room for at least ${PlanRules.MIN_EASY_KM} km (R-44)."
        }
        if (easyDays.isEmpty() && long != null && easyBudget(long) < 0) {
            val cut = maxOf(PlanRules.MIN_EASY_KM, floor(easyBudget(0) / longDays.size).toInt())
            if (cut < long) {
                repairs += "Week $n: the long run was cut from $long to $cut km, so the weekly volume keeps its target (R-44)."
                long = cut
            }
        }
        longDays.forEach { day -> workouts += sessions.longRun(n, day, checkNotNull(long), shortLong) }
        if (easyDays.isNotEmpty()) {
            // An easy run is never longer than the week's long run (or a standard long run in weeks without one): the rest is not run.
            val maxEasy = maxOf(PlanRules.MIN_EASY_KM, long ?: (week.targetKm * PlanRules.LONG_RUN_SHARE).roundToInt())
            val wanted = maxOf(easyDays.size * PlanRules.MIN_EASY_KM, floor(easyBudget(long)).toInt())
            val total = minOf(wanted, easyDays.size * maxEasy)
            if (total < wanted) notes += "Week $n: easy days are at most $maxEasy km, so weekly volume is ${wanted - total} km below its target of ${week.targetKm} km."
            val each = total / easyDays.size
            val extra = total % easyDays.size
            easyDays.forEachIndexed { i, day -> workouts += sessions.easyRun(n, day, each + if (i < extra) 1 else 0, shortEasy) }
        } else if (easyBudget(long) > 1) {
            notes += "Week $n: the week has no easy days, so weekly volume is ${easyBudget(long).roundToInt()} km below its target of ${week.targetKm} km."
        }
        // R-53 against the actual weekly volume: a threshold workout above P-30 is dosed again.
        val actual = volume(workouts).toDouble()
        workouts.replaceAll { w ->
            if ((w.type == WorkoutType.THRESHOLD || w.type == WorkoutType.TEMPO) && ParadigmChecks.thresholdKm(w) > actual * PlanRules.MAX_THRESHOLD_SHARE + 1e-9) {
                redose(week.copy(targetKm = floor(actual).toInt()), w)
            } else {
                w
            }
        }
        slots.forEachIndexed { day, slot ->
            // Training-Recovery.md: rest in deload weeks, otherwise an optional morning run. Secondary workouts are cut first (R-96 step 1).
            if (slot.focus == TrainingFocus.RECOVERY && week.role != WeekRole.DELOAD) workouts += sessions.morningRun(n, day, secondary = false)
            if (slot.secondary && slot.focus != null && slot.focus != TrainingFocus.RECOVERY && week.role != WeekRole.DELOAD) {
                workouts += sessions.morningRun(n, day, secondary = true)
            }
        }
        return workouts to long
    }

    /**
     * R-41: the long run is P-20 of weekly volume, increases by at most 1 km per load week, has the distance's cap (P-15)
     * and is under 2 hours (K-07). The variant Short (~75 % of the latest long run) in deload and run-in weeks.
     */
    private fun longRunKm(week: PlannedWeek, previousLong: Int?): Int {
        val standard = (week.targetKm * PlanRules.LONG_RUN_SHARE).roundToInt()
        val short = week.role == WeekRole.DELOAD || week.role == WeekRole.RUN_IN
        if (short) return maxOf(PlanRules.MIN_EASY_KM, ((previousLong ?: standard) * PlanRules.SHORT_LONG_RUN_SHARE).roundToInt())
        var km = standard
        previousLong?.let { km = minOf(km, it + PlanRules.LONG_RUN_MAX_INCREASE_KM) }
        PlanRules.longRunCapKm(goal.distance)?.let { km = minOf(km, it) }
        val twoHours = floor(PlanRules.MAX_LONG_RUN_MINUTES * 60 / levels.easy.paceMid).toInt()
        if (km > twoHours) {
            repairs += "Week ${week.number}: the long run was cut from $km to $twoHours km, so it is under 2 hours (K-07, R-96 step 3)."
            km = twoHours
        }
        return maxOf(PlanRules.MIN_EASY_KM, km)
    }

    /** The speed day: 10-20-30 with the number of blocks by the week's role and block (Training-10-20-30.md, Role of the week). */
    private fun tenTwentyThirtyBlocks(week: PlannedWeek): Int = when (week.role) {
        WeekRole.LOAD_2 -> when (week.cycle) { 1 -> 2; 2 -> 3; else -> 4 }
        WeekRole.LOAD_3 -> if (week.cycle == 1) 3 else 4
        else -> 2
    }

    /**
     * The threshold/tempo day: the rotation in Plan-rules.md (pyramid, tempo, 20 × 400) and the variant by the week's role
     * and block. If the week has two threshold/tempo days, the second gets the next definition in the rotation (R-51). The
     * threshold work is kept below P-30 of weekly volume (R-53): first as sub-threshold, then with a shorter variant.
     */
    private fun thresholdTempo(week: PlannedWeek, day: Int, index: Int): Workout {
        val rotation = when (week.role) {
            WeekRole.LOAD_2 -> 1
            WeekRole.LOAD_3 -> 2
            else -> 0
        }
        val workout = when ((rotation + index) % 3) {
            0 -> pyramid(week, day)
            1 -> sessions.tempo(week.number, day, tempoVariant(week))
            else -> fourHundreds(week, day)
        }
        // R-53: the race week's 3 × 3′ at threshold is too much in a small week; then the tempo's race-week variant (10 min) is used.
        if (ParadigmChecks.thresholdKm(workout) > week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 && week.role == WeekRole.RACE_WEEK) {
            repairs += "Week ${week.number}: ${workout.title} became Tempo 10 min, so the threshold work is at most ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % of weekly volume (K-02, R-53)."
            return sessions.tempo(week.number, day, Sessions.Tempo.T10)
        }
        return workout
    }

    /** A threshold workout dosed again against [week]'s actual volume: the same definition, otherwise Tempo 10 min (sub-threshold). */
    private fun redose(week: PlannedWeek, workout: Workout): Workout {
        val again = when (workout.definition) {
            "Training-Pyramid.md" -> pyramid(week, workout.day)
            "Training-20x400.md" -> fourHundreds(week, workout.day)
            else -> workout
        }
        if (ParadigmChecks.thresholdKm(again) <= week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9) return again
        repairs += "Week ${week.number}: ${workout.title} became Tempo 10 min, so the threshold work is at most ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % of weekly volume (K-02, R-53)."
        return sessions.tempo(week.number, workout.day, Sessions.Tempo.T10)
    }

    private fun pyramid(week: PlannedWeek, day: Int): Workout {
        val variants = when (week.role) {
            WeekRole.DELOAD -> listOf(Sessions.Pyramid.P2552)
            WeekRole.RACE_WEEK -> listOf(Sessions.Pyramid.P333)
            else -> if (week.cycle >= 4) listOf(Sessions.Pyramid.P25852, Sessions.Pyramid.P24642, Sessions.Pyramid.P2552) else listOf(Sessions.Pyramid.P24642, Sessions.Pyramid.P2552)
        }
        // The first weeks of a block and the run-in are sub-threshold (Athlete-zones.md: rebuilding and the first weeks of a block).
        val tryThreshold = week.role == WeekRole.LOAD_2 || week.role == WeekRole.LOAD_3 || week.role == WeekRole.RACE_WEEK
        return dosed(week, variants.flatMap { v -> listOfNotNull(if (tryThreshold) v to true else null, v to false) }) { (v, threshold) ->
            sessions.pyramid(week.number, day, v, threshold)
        }
    }

    private fun fourHundreds(week: PlannedWeek, day: Int): Workout {
        val count = when {
            week.role != WeekRole.LOAD_3 -> 10
            week.cycle <= 3 -> 10
            week.cycle <= 5 -> 15
            else -> 20
        }
        val counts = listOf(count, 10, 5).distinct().filter { it <= count }
        return dosed(week, counts.flatMap { listOf(it to true, it to false) }) { (c, threshold) -> sessions.fourHundreds(week.number, day, c, threshold) }
    }

    private fun tempoVariant(week: PlannedWeek): Sessions.Tempo = when {
        week.role == WeekRole.RACE_WEEK -> Sessions.Tempo.T10
        week.role != WeekRole.LOAD_2 -> Sessions.Tempo.T15
        week.cycle == 1 -> Sessions.Tempo.T15
        week.cycle <= 3 -> Sessions.Tempo.T20
        else -> Sessions.Tempo.T2X12
    }

    /**
     * R-53: the first of [options] whose threshold work (threshold and short threshold reps) is at most P-30 of weekly
     * volume; otherwise the last option. A choice other than the first becomes a repair in the report.
     */
    private fun <T> dosed(week: PlannedWeek, options: List<T>, build: (T) -> Workout): Workout {
        val built = options.asSequence().map(build)
        val chosen = built.firstOrNull { ParadigmChecks.thresholdKm(it) <= week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 }
            ?: build(options.last())
        val first = build(options.first())
        if (chosen.title != first.title || chosen.level != first.level) {
            repairs += "Week ${week.number}: ${first.title}${first.level?.let { " ($it)" } ?: ""} became ${chosen.title}" +
                "${chosen.level?.let { " ($it)" } ?: ""}, so the threshold work is at most ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % of weekly volume (K-02, R-53)."
        }
        return chosen
    }

    /** R-71: the recovery after a race (Training-Recovery.md, Dosing). */
    private fun recovery(race: Race): PlanRules.Recovery = checkNotNull(PlanRules.recovery(race.distance, race.km))

    private companion object {
        val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

        /** Weekly volume: the sum of the distances without morning runs, rounded to whole km (R-26). */
        fun volume(workouts: List<Workout>): BigDecimal = workouts.filter { it.type != WorkoutType.MORNING_RUN }
            .mapNotNull { it.distance }.fold(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP)
    }
}
