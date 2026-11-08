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

/** Det primære mål, som planen bygges mod: distance, km (null for "Run longer") og dato. */
data class PlanGoal(val distance: GoalDistance, val km: Double?, val date: LocalDate) {
    val race: Boolean get() = distance != GoalDistance.RUN_LONGER && km != null

    /** Navnet i titler og labels, f.eks. "5 km" eller "12,5 km". */
    val name: String
        get() = if (distance == GoalDistance.DISTANCE_IN_KM) {
            "${BigDecimal(checkNotNull(km)).stripTrailingZeros().toPlainString().replace('.', ',')} km"
        } else {
            distance.label
        }
}

/**
 * CMD-02 "Plan blocks and weeks" og CMD-01 "Calculate workouts" bygget fra bunden efter Plan-regler.md (afsnit 1–8 og
 * 11): blokke og uger ([PlanWeeks]), ugens dage, testløb og målløb med restitution, volumen fordelt på dagene, valg af
 * pas og varianter ([Sessions]) og rettelser efter R-96. [repairs] og [notes] kommer med i kvalitetsrapporten.
 */
class BuildTrainingPlan(
    private val planId: String,
    private val start: LocalDate,
    private val goal: PlanGoal,
    private val testRaces: List<TestRace>,
    availableDays: List<AvailableDay>?,
    weeklyKm: Int?,
    private val zones: ZoneValues,
) {

    val repairs = mutableListOf<String>()
    val notes = mutableListOf<String>()

    private val days: List<AvailableDay> = availableDays?.takeIf { it.isNotEmpty() } ?: PlanRules.DEFAULT_WEEK.also {
        notes += "Atleten har ikke sat tilgængelige dage (Feature-002); planen bruger ugestrukturen fra 5k-2026."
    }
    private val startKm: Int = weeklyKm ?: PlanRules.DEFAULT_WEEKLY_KM.also {
        notes += "Atleten har ikke sat en ugentlig distance (Feature-002); startvolumen er ${PlanRules.DEFAULT_WEEKLY_KM} km."
    }
    private val levels = Levels(zones)
    private val sessions = Sessions(planId, levels)

    /** Et løb på en dag: testløb eller målløb. */
    private data class Race(val distance: GoalDistance, val km: Double, val name: String, val goal: Boolean)

    /** En dag i planen: dagens fokus (null = hvile), om dagen har et sekundært pas, og et evt. løb. */
    private data class Slot(var focus: TrainingFocus?, var secondary: Boolean, var race: Race? = null)

    fun build(): TrainingPlan {
        val weekCount = (ChronoUnit.DAYS.between(start, goal.date).toInt() / 7 + 1).coerceAtLeast(1)
        val planned = PlanWeeks.plan(weekCount, goal.distance, startKm)
        val slots = slots(planned)
        placeRaces(planned, slots)
        separateQuality(slots)

        val workouts = mutableListOf<Workout>()
        var previousLong: Int? = null
        // Ugevolumen for de uger, der tæller som reference i K-03 (ikke deload eller race-uge).
        val references = mutableMapOf<Int, Double>()
        for (week in planned.weeks) {
            val weekSlots = slots.subList((week.number - 1) * 7, week.number * 7)
            // R-21 og K-03: ugevolumen er højst P-10 over den største af de 4 foregående uger (deload- og race-uger tæller
            // ikke); 1 km er tilladt for afrunding.
            val reference = (week.number - 4 until week.number).mapNotNull { references[it] }.maxOrNull()
                ?.takeIf { weekSlots.none { it.race != null } }
            val allowed = reference?.let { floor(it * (1 + PlanRules.MAX_WEEKLY_INCREASE) + 1.0).toInt() }
            val target = if (allowed != null && allowed < week.targetKm) week.copy(targetKm = allowed) else week
            var (weekWorkouts, long) = week(target, weekSlots, previousLong)
            // R-96 for K-03: er ugen stadig for stor (kvalitetspas og mindste easy-pas fylder mere end målet), fjernes
            // easy-dage (søndag først), og til sidst bliver det seneste kvalitetspas et roligt løb.
            var attempts = 0
            while (allowed != null && volume(weekWorkouts).toDouble() > allowed && attempts++ < 7) {
                val easy = weekSlots.indices.lastOrNull { weekSlots[it].focus == TrainingFocus.EASY_RUN }
                val quality = weekSlots.indices.lastOrNull { weekSlots[it].race == null && weekSlots[it].focus?.quality == true }
                when {
                    easy != null -> {
                        weekSlots[easy].focus = null
                        repairs += "Uge ${week.number}, ${DAY_NAMES[easy]}: det rolige løb er fjernet, så ugevolumen stiger højst ${(PlanRules.MAX_WEEKLY_INCREASE * 100).roundToInt()} % (K-03, R-96 trin 2/4)."
                    }
                    quality != null -> {
                        weekSlots[quality].focus = TrainingFocus.EASY_RUN
                        repairs += "Uge ${week.number}, ${DAY_NAMES[quality]}: kvalitetspasset blev et roligt løb, så ugevolumen stiger højst ${(PlanRules.MAX_WEEKLY_INCREASE * 100).roundToInt()} % (K-03, R-96 trin 6)."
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
                    week.role == WeekRole.RACE_WEEK -> "Race-uge – ${goal.name}"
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
            footnote = "Ved træthed skæres morgenløb først, derefter søndagsvolumen – kvalitetspas beskyttes. Efter hvert testløb " +
                "foreslås en ny LT, og paces genberegnes fra næste uge. Stop op ved tidlige tegn på overbelastning: stigende puls " +
                "ved samme pace, dårlig søvn eller ømhed i sener.",
            closingMessage = ClosingMessage(
                "Næste skridt",
                "Registrér resultatet, godkend den nye LT, og sæt næste mål ud fra træningsparadigmet.",
            ),
            workouts = workouts.sortedWith(compareBy({ it.week }, { it.day }, { it.type == WorkoutType.MORNING_RUN })),
        )
    }

    /** R-30: hver dag har det fokus, atleten har valgt. Race-ugens long run bliver et roligt løb (R-41, Rotation). */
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
     * R-32, R-33, R-71 og R-72: testløb og målløb tager pladsen for dagens kvalitetspas (ellers fjernes ugens første
     * kvalitetspas), dagen før er rolig, og restitutionen efter følger Training-Recovery.md.
     */
    private fun placeRaces(planned: PlannedWeeks, slots: MutableList<Slot>) {
        val races = buildList {
            for (test in testRaces) {
                val km = test.distance.km?.toDouble()
                if (km == null) {
                    notes += "Testløbet ${test.distance.label} ${test.date} har ingen distance og er ikke placeret."
                    continue
                }
                add(test.date to Race(test.distance, km, test.distance.label, goal = false))
            }
            if (goal.race) add(goal.date to Race(goal.distance, checkNotNull(goal.km), goal.name, goal = true))
        }.sortedBy { it.first }

        for ((date, race) in races) {
            val index = ChronoUnit.DAYS.between(start, date).toInt()
            if (index !in slots.indices) {
                notes += "${if (race.goal) "Målløbet" else "Testløbet"} ${race.name} ${date} ligger uden for planen og er ikke placeret."
                continue
            }
            val week = planned.weeks[index / 7]
            if (!race.goal && week.role == WeekRole.DELOAD) {
                notes += "Testløbet ${race.name} ${date} ligger i en deload-uge (Training-Race.md: aldrig i en deload-uge)."
            }
            val slot = slots[index]
            if (slot.focus?.quality != true) {
                // R-32: ugens første kvalitetspas fjernes.
                val monday = index - index % 7
                (monday until monday + 7).firstOrNull { it != index && slots[it].race == null && slots[it].focus?.quality == true }
                    ?.let { slots[it].focus = null }
            }
            slot.race = race
            slot.focus = null
            // R-33: dagen før er rolig: kun et roligt løb eller morgenløb, ellers hvile.
            slots.getOrNull(index - 1)?.takeIf { it.race == null }?.let { before ->
                if (before.focus != TrainingFocus.EASY_RUN && before.focus != TrainingFocus.RECOVERY) before.focus = null
            }
            // R-71/R-72: recovery-dage først (dagen efter er hvile), derefter rolige løb i stedet for kvalitetspas.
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
            // R-72 og K-11: målløbet er planens sidste pas; dagene efter er recovery (hvile).
            if (race.goal) for (i in index + 1 until slots.size) slots[i].let { it.focus = null; it.secondary = false }
        }
    }

    /**
     * R-96, trin 6, for K-01 og K-08: højst 2 kvalitetspas pr. uge (løb tæller med; de seneste bliver rolige løb), og et
     * kvalitetspas dagen efter et kvalitetspas, et løb eller en long run, eller en long run dagen efter en long run, bliver
     * et roligt løb. Løb flyttes aldrig.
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
                    repairs += "Uge ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: kvalitetspasset blev et roligt løb, fordi ugen har højst 2 kvalitetspas (K-01, R-96 trin 6)."
                }
            }
        }
        for (i in 1 until slots.size) {
            val before = slots[i - 1]
            val slot = slots[i]
            if (slot.race != null) continue
            if (slot.focus?.quality == true && (quality(before) || before.focus == TrainingFocus.LONG_RUN)) {
                slot.focus = TrainingFocus.EASY_RUN
                repairs += "Uge ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: kvalitetspasset blev et roligt løb, fordi dagen før var hård (K-01/K-08, R-96 trin 6)."
            } else if (slot.focus == TrainingFocus.LONG_RUN && before.focus == TrainingFocus.LONG_RUN) {
                slot.focus = TrainingFocus.EASY_RUN
                repairs += "Uge ${i / 7 + 1}, ${DAY_NAMES[i % 7]}: long run blev et roligt løb, fordi dagen før var long run (K-08, R-96 trin 3)."
            }
        }
    }

    /**
     * Ugens workouts: kvalitetspas og løb først (R-40), så long run (R-41) og til sidst easy-dagene, der deler resten
     * (R-42, R-44). Returnerer også long runs distance.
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
        // Strides og pauserne mellem dem tæller med i ugevolumen; de lægges oven i long runs og de rolige løbs km.
        val longStrides = sessions.longRun(n, 0, 0, shortLong).distance?.toDouble() ?: 0.0
        val easyStrides = sessions.easyRun(n, 0, 0, shortEasy).distance?.toDouble() ?: 0.0
        fun easyBudget(long: Int?) = week.targetKm - fixedKm - longDays.size * ((long ?: 0) + longStrides) - easyDays.size * easyStrides

        var long = if (longDays.isEmpty()) null else longRunKm(week, previousLong)
        // R-44: er resten for lille til, at hver easy-dag får mindst P-21, fjernes easy-dage først (søndag først, derefter
        // de seneste), og long run skæres kun, når der ingen easy-dage er tilbage (paradigmet: søndagsvolumen før long run).
        while (easyDays.isNotEmpty() && easyBudget(long) < easyDays.size * PlanRules.MIN_EASY_KM) {
            val removed = easyDays.removeAt(easyDays.lastIndex)
            repairs += "Uge $n, ${DAY_NAMES[removed]}: det rolige løb er fjernet, fordi ugevolumen ikke giver plads til mindst ${PlanRules.MIN_EASY_KM} km (R-44)."
        }
        if (easyDays.isEmpty() && long != null && easyBudget(long) < 0) {
            val cut = maxOf(PlanRules.MIN_EASY_KM, floor(easyBudget(0) / longDays.size).toInt())
            if (cut < long) {
                repairs += "Uge $n: long run skåret fra $long til $cut km, så ugevolumen holder målet (R-44)."
                long = cut
            }
        }
        longDays.forEach { day -> workouts += sessions.longRun(n, day, checkNotNull(long), shortLong) }
        if (easyDays.isNotEmpty()) {
            // Et roligt løb er aldrig længere end ugens long run (eller en standard long run i uger uden): resten løbes ikke.
            val maxEasy = maxOf(PlanRules.MIN_EASY_KM, long ?: (week.targetKm * PlanRules.LONG_RUN_SHARE).roundToInt())
            val wanted = maxOf(easyDays.size * PlanRules.MIN_EASY_KM, floor(easyBudget(long)).toInt())
            val total = minOf(wanted, easyDays.size * maxEasy)
            if (total < wanted) notes += "Uge $n: easy-dagene er højst $maxEasy km, så ugevolumen er ${wanted - total} km under målet på ${week.targetKm} km."
            val each = total / easyDays.size
            val extra = total % easyDays.size
            easyDays.forEachIndexed { i, day -> workouts += sessions.easyRun(n, day, each + if (i < extra) 1 else 0, shortEasy) }
        } else if (easyBudget(long) > 1) {
            notes += "Uge $n: ugen har ingen easy-dage, så ugevolumen er ${easyBudget(long).roundToInt()} km under målet på ${week.targetKm} km."
        }
        // R-53 mod den faktiske ugevolumen: et threshold-pas, der er over P-30, doseres igen.
        val actual = volume(workouts).toDouble()
        workouts.replaceAll { w ->
            if ((w.type == WorkoutType.THRESHOLD || w.type == WorkoutType.TEMPO) && ParadigmChecks.thresholdKm(w) > actual * PlanRules.MAX_THRESHOLD_SHARE + 1e-9) {
                redose(week.copy(targetKm = floor(actual).toInt()), w)
            } else {
                w
            }
        }
        slots.forEachIndexed { day, slot ->
            // Training-Recovery.md: hvile i deload-uger, ellers et valgfrit morgenløb. Sekundære pas skæres først (R-96 trin 1).
            if (slot.focus == TrainingFocus.RECOVERY && week.role != WeekRole.DELOAD) workouts += sessions.morningRun(n, day, secondary = false)
            if (slot.secondary && slot.focus != null && slot.focus != TrainingFocus.RECOVERY && week.role != WeekRole.DELOAD) {
                workouts += sessions.morningRun(n, day, secondary = true)
            }
        }
        return workouts to long
    }

    /**
     * R-41: long run er P-20 af ugevolumen, stiger højst 1 km pr. belastningsuge, har distancens loft (P-15) og er under
     * 2 timer (K-07). Varianten Kort (~75 % af seneste long run) i deload- og indkøringsuger.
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
            repairs += "Uge ${week.number}: long run skåret fra $km til $twoHours km, så den er under 2 timer (K-07, R-96 trin 3)."
            km = twoHours
        }
        return maxOf(PlanRules.MIN_EASY_KM, km)
    }

    /** Speed-dagen: 10-20-30 med antal blokke efter ugens rolle og blok (Training-10-20-30.md, Ugens rolle). */
    private fun tenTwentyThirtyBlocks(week: PlannedWeek): Int = when (week.role) {
        WeekRole.LOAD_2 -> when (week.cycle) { 1 -> 2; 2 -> 3; else -> 4 }
        WeekRole.LOAD_3 -> if (week.cycle == 1) 3 else 4
        else -> 2
    }

    /**
     * Threshold/tempo-dagen: rotationen i Plan-regler.md (pyramide, tempo, 20 × 400) og varianten efter ugens rolle og
     * blok. Har ugen to threshold/tempo-dage, får den anden næste definition i rotationen (R-51). Threshold-arbejdet holdes
     * under P-30 af ugevolumen (R-53): først som sub-threshold, så med en kortere variant.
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
        // R-53: race-ugens 3 × 3′ i threshold er for meget i en lille uge; så bruges tempoets race-uge-variant (10 min).
        if (ParadigmChecks.thresholdKm(workout) > week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 && week.role == WeekRole.RACE_WEEK) {
            repairs += "Uge ${week.number}: ${workout.title} blev Tempo 10 min, så threshold-arbejdet er højst ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % af ugevolumen (K-02, R-53)."
            return sessions.tempo(week.number, day, Sessions.Tempo.T10)
        }
        return workout
    }

    /** Et threshold-pas doseret igen mod [week]s faktiske volumen: samme definition, ellers Tempo 10 min (sub-threshold). */
    private fun redose(week: PlannedWeek, workout: Workout): Workout {
        val again = when (workout.definition) {
            "Training-Pyramid.md" -> pyramid(week, workout.day)
            "Training-20x400.md" -> fourHundreds(week, workout.day)
            else -> workout
        }
        if (ParadigmChecks.thresholdKm(again) <= week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9) return again
        repairs += "Uge ${week.number}: ${workout.title} blev Tempo 10 min, så threshold-arbejdet er højst ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % af ugevolumen (K-02, R-53)."
        return sessions.tempo(week.number, workout.day, Sessions.Tempo.T10)
    }

    private fun pyramid(week: PlannedWeek, day: Int): Workout {
        val variants = when (week.role) {
            WeekRole.DELOAD -> listOf(Sessions.Pyramid.P2552)
            WeekRole.RACE_WEEK -> listOf(Sessions.Pyramid.P333)
            else -> if (week.cycle >= 4) listOf(Sessions.Pyramid.P25852, Sessions.Pyramid.P24642, Sessions.Pyramid.P2552) else listOf(Sessions.Pyramid.P24642, Sessions.Pyramid.P2552)
        }
        // Første uger af en blok og indkøring er sub-threshold (Athlete-zones.md: genopbygning og første uger af en blok).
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
     * R-53: den første af [options], hvis threshold-arbejde (threshold og korte threshold-stykker) er højst P-30 af
     * ugevolumen; ellers den sidste mulighed. Et valg ud over den første bliver en rettelse i rapporten.
     */
    private fun <T> dosed(week: PlannedWeek, options: List<T>, build: (T) -> Workout): Workout {
        val built = options.asSequence().map(build)
        val chosen = built.firstOrNull { ParadigmChecks.thresholdKm(it) <= week.targetKm * PlanRules.MAX_THRESHOLD_SHARE + 1e-9 }
            ?: build(options.last())
        val first = build(options.first())
        if (chosen.title != first.title || chosen.level != first.level) {
            repairs += "Uge ${week.number}: ${first.title}${first.level?.let { " ($it)" } ?: ""} blev ${chosen.title}" +
                "${chosen.level?.let { " ($it)" } ?: ""}, så threshold-arbejdet er højst ${(PlanRules.MAX_THRESHOLD_SHARE * 100).roundToInt()} % af ugevolumen (K-02, R-53)."
        }
        return chosen
    }

    /** R-71: restitutionen efter et løb (Training-Recovery.md, Dosering); en manuel distance som nærmeste distance rundet op. */
    private fun recovery(race: Race): CalculateWorkouts.Recovery {
        val distance = when {
            race.distance != GoalDistance.DISTANCE_IN_KM -> race.distance
            race.km <= 1.7 -> GoalDistance.ONE_MILE
            race.km <= 5.0 -> GoalDistance.FIVE_KM
            race.km <= 10.0 -> GoalDistance.TEN_KM
            else -> GoalDistance.HALF_MARATHON
        }
        return checkNotNull(CalculateWorkouts.Recovery.of(distance))
    }

    private companion object {
        val DAY_NAMES = listOf("mandag", "tirsdag", "onsdag", "torsdag", "fredag", "lørdag", "søndag")

        /** Ugevolumen: summen af distancerne uden morgenløb, rundet til hele km (R-26). */
        fun volume(workouts: List<Workout>): BigDecimal = workouts.filter { it.type != WorkoutType.MORNING_RUN }
            .mapNotNull { it.distance }.fold(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP)
    }
}
