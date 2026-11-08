package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AvailableDay
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.TrainingFocus
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md
// Tjekkene står i TrainingParadigme/Plan-regler.md, afsnit 12 og 13.

/** Krav (paradigmets sikkerhedsregler) eller mål (paradigmets kvalitetsprincipper). */
enum class CheckKind { REQUIREMENT, GOAL }

/** Opfyldt, ikke opfyldt eller ikke målt (R-111). */
enum class CheckStatus { MET, NOT_MET, NOT_MEASURED }

/** Resultatet af ét paradigme-tjek: ID (K-xx), titel, status, de uger det gælder, og hvorfor. */
data class CheckResult(
    val id: String,
    val kind: CheckKind,
    val title: String,
    val paradigm: String,
    val status: CheckStatus,
    val weeks: List<Int> = emptyList(),
    val reason: String? = null,
)

/** Km i én zone. [zone] er null for trin uden zone (f.eks. strides og racepace). */
data class ZoneKm(val zone: String?, val km: BigDecimal)

/** Fordelingen af ugens km på zoner (R-113) og andelen under LT1 i procent. */
data class WeekIntensity(val week: Int, val zones: List<ZoneKm>, val belowLt1Percent: Int)

/** Quality report (AGG-03, R-110 til R-114). */
data class QualityReport(
    val checks: List<CheckResult>,
    val repairs: List<String>,
    val notes: List<String>,
    val intensity: List<WeekIntensity>,
) {
    /** Krav, der ikke er opfyldt: planen er gemt med en advarsel (R-97). */
    fun failedRequirements(): List<CheckResult> = checks.filter { it.kind == CheckKind.REQUIREMENT && it.status == CheckStatus.NOT_MET }
}

/**
 * Paradigme-tjekkene K-01 til K-27 (Plan-regler.md, afsnit 12) for en training plan. Tjekkene gælder både planer, motoren
 * har bygget efter reglerne, og den importerede 5k-2026; et tjek, der kræver oplysninger, planen ikke har (f.eks.
 * definitionen af et pas i den importerede plan), er *ikke målt*.
 */
class ParadigmChecks(
    private val plan: TrainingPlan,
    private val zones: ZoneValues,
    private val testRaces: List<TestRace>,
    private val availableDays: List<AvailableDay>?,
) {

    private val byDay: Map<Int, List<Workout>> = plan.workouts.groupBy { index(it) }
    private val weeks = plan.weeks.associateBy { it.number }

    /**
     * Rapporten med alle tjek, [repairs] og [notes] fra beregningen. [changed] er antallet af pas fra genberegningens start,
     * der er ændret i forhold til den gamle plan (K-27), og [keptChanged] de bevarede pas, der alligevel er ændret (K-12).
     */
    fun report(repairs: List<String>, notes: List<String>, changed: Int?, keptChanged: List<Int>): QualityReport {
        val checks = listOf(
            k01(), k02(), k03(), k04(), k05(), k06(), k07(), k08(), k09(), k10(), k11(), k12(keptChanged),
            k20(), k21(), k22(), k23(), k24(), k25(), k26(), k27(changed),
        )
        val notMeasured = listOf(
            "Ikke målt: vægten forskydes mod atletens svagheder (Faser: Generel fase) – svagheder er ikke et input.",
            "Ikke målt: styrke 2 × 20 min/uge (Energisystemer og pastyper) – styrketræning er uden for løsningen.",
            "Ikke målt: tegn på træthed og overbelastning (Restitution og tilpasning) – kræver data fra gennemførte pas.",
        )
        // En uge kan beregnes flere gange under en rettelse (R-96); hver rettelse og note står kun én gang.
        return QualityReport(checks, repairs.distinct(), (notes + notMeasured).distinct(), intensity())
    }

    // --- Krav ----------------------------------------------------------------------------------------------------------

    private fun k01(): CheckResult {
        val counts = plan.weeks.filter { week -> plan.workouts.count { it.week == week.number && it.type in QUALITY } > 2 }.map { it.number }
        val consecutive = byDay.keys.sorted().filter { i -> hard(i) && hard(i - 1) }.map { it / 7 + 1 }
        val failed = (counts + consecutive).distinct().sorted()
        return check(
            "K-01", CheckKind.REQUIREMENT, "Højst 2 kvalitetspas pr. uge, aldrig på hinanden følgende dage",
            "Intensitetsfordeling og dosering; kerneprincip 5", failed,
            "Ugen har mere end 2 kvalitetspas eller kvalitetspas på dage i træk.",
        )
    }

    private fun k02(): CheckResult {
        val failed = plan.workouts.filter { it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO }.filter { w ->
            val volume = weeks[w.week]?.volume?.toDouble() ?: return@filter false
            volume > 0 && thresholdKm(w) > volume * PlanRules.MAX_THRESHOLD_SHARE + 1e-9
        }.map { it.week }.distinct()
        return check(
            "K-02", CheckKind.REQUIREMENT, "Threshold-arbejdet i et pas er højst ${percent(PlanRules.MAX_THRESHOLD_SHARE)} af ugevolumen",
            "Intensitetsfordeling og dosering", failed,
            "Km i threshold og korte threshold-stykker er over ${percent(PlanRules.MAX_THRESHOLD_SHARE)} af ugevolumen.",
        )
    }

    /**
     * K-03: ugevolumen er højst P-10 over den største af de 4 foregående uger. Deload-uger, race-ugen og uger med et
     * testløb tæller hverken som reference eller tjekkes: et testløbs distance er atletens valg, ikke progression. Så
     * sammenlignes ugen efter en deload-uge med ugen før deload. 1 km er tilladt for afrunding til hele km.
     */
    private fun k03(): CheckResult {
        val failed = mutableListOf<Int>()
        fun counts(week: Week) = !week.deload && !week.race && plan.workouts.none { it.week == week.number && it.type == WorkoutType.TEST_RACE }
        for (week in plan.weeks) {
            val volume = week.volume?.toDouble() ?: continue
            if (!counts(week)) continue
            val reference = plan.weeks.filter { it.number in week.number - 4 until week.number && counts(it) }
                .mapNotNull { it.volume?.toDouble() }.maxOrNull() ?: continue
            if (volume > reference * (1 + PlanRules.MAX_WEEKLY_INCREASE) + 1.0) failed += week.number
        }
        return check(
            "K-03", CheckKind.REQUIREMENT, "Ugevolumen stiger højst ${percent(PlanRules.MAX_WEEKLY_INCREASE)} pr. uge",
            "Kerneprincip 5; Restitution og tilpasning", failed,
            "Ugevolumen stiger mere end ${percent(PlanRules.MAX_WEEKLY_INCREASE)} (+1 km for afrunding) fra ugen før.",
        )
    }

    /** K-04 (åben beslutning 6: krav eller mål) vurderes som et mål. */
    private fun k04(): CheckResult {
        val failed = plan.weeks.zipWithNext().filter { (a, b) ->
            !a.deload && !b.deload && !b.race &&
                (b.volume ?: BigDecimal.ZERO) > (a.volume ?: BigDecimal.ZERO) && qualityMinutes(b.number) > qualityMinutes(a.number)
        }.map { it.second.number }
        return check(
            "K-04", CheckKind.GOAL, "Ugevolumen og kvalitetspassenes længde stiger ikke i samme uge",
            "Kerneprincip 5", failed,
            "Både ugevolumen og kvalitetspassenes samlede tid stiger fra ugen før.",
        )
    }

    private fun k05(): CheckResult {
        val failed = mutableListOf<Int>()
        var run = 0
        for (week in plan.weeks) {
            run = if (week.deload || week.race || week.role == WeekRole.RUN_IN) 0 else run + 1
            if (run > PlanRules.LOAD_WEEKS_PER_BLOCK) failed += week.number
        }
        return check(
            "K-05", CheckKind.REQUIREMENT, "En deload-uge senest hver ${PlanRules.WEEKS_PER_BLOCK}. uge",
            "Restitution og tilpasning", failed,
            "Mere end ${PlanRules.LOAD_WEEKS_PER_BLOCK} belastningsuger i træk uden deload.",
        )
    }

    private fun k06(): CheckResult {
        val failed = mutableListOf<Int>()
        for (race in plan.workouts.filter { it.type == WorkoutType.TEST_RACE || it.type == WorkoutType.RACE }) {
            val recovery = raceDistance(race)?.let { CalculateWorkouts.Recovery.of(it) } ?: continue
            val i = index(race)
            val ok = (1..recovery.recoveryDays).all { d ->
                val after = byDay[i + d].orEmpty()
                if (d == 1) after.isEmpty() else after.all { it.type == WorkoutType.MORNING_RUN }
            } && (recovery.recoveryDays + 1 until recovery.firstQualityDay).none { d -> byDay[i + d].orEmpty().any { it.type in QUALITY } }
            if (!ok) failed += race.week
        }
        return check(
            "K-06", CheckKind.REQUIREMENT, "Restitutionen efter testløb og målløb følger Training-Recovery.md",
            "Faser: Skarpning og taper; Training-Recovery.md", failed,
            "Dagene efter løbet har pas, som restitutionstabellen ikke tillader.",
        )
    }

    private fun k07(): CheckResult {
        val long = plan.workouts.filter { it.type == WorkoutType.LONG_RUN }
        val failed = long.filter { w ->
            val minutes = w.totalTime ?: 0
            val aboveLt1 = runSteps(w).any { it.zone != null && it.zone !in BELOW_LT1 }
            minutes > PlanRules.MAX_LONG_RUN_MINUTES || aboveLt1
        }.map { it.week }
        return check(
            "K-07", CheckKind.REQUIREMENT, "Long run er under LT1 og under ${PlanRules.MAX_LONG_RUN_MINUTES / 60} timer",
            "Long run", failed,
            "Long run varer mere end 2 timer eller har trin over LT1.",
        )
    }

    private fun k08(): CheckResult {
        val failed = plan.workouts.filter { it.type == WorkoutType.LONG_RUN }.filter { w ->
            byDay[index(w) + 1].orEmpty().any { it.type in QUALITY || it.type == WorkoutType.LONG_RUN }
        }.map { it.week }
        return check(
            "K-08", CheckKind.REQUIREMENT, "Dagen efter long run er hverken kvalitetspas eller long run",
            "Long run", failed,
            "Dagen efter long run har et kvalitetspas eller en long run.",
        )
    }

    private fun k09(): CheckResult {
        val title = "Hvert pas har en definitionsfil, en type, der passer til dagen, og et formål"
        val paradigm = "Energisystemer og pastyper; kerneprincip 4"
        if (plan.workouts.all { it.definition == null }) {
            return CheckResult("K-09", CheckKind.REQUIREMENT, title, paradigm, CheckStatus.NOT_MEASURED, reason = "Planen registrerer ikke definitionen af sine pas (importeret).")
        }
        val focus = availableDays?.associate { it.day.value - 1 to it.focus }
        val failed = plan.workouts.filter { w ->
            w.definition == null || w.purpose.isBlank() || focus != null && !matches(w.type, focus[w.day])
        }.map { it.week }
        return check("K-09", CheckKind.REQUIREMENT, title, paradigm, failed, "Et pas mangler definition eller formål, eller typen passer ikke til dagens fokus.")
    }

    private fun k10(): CheckResult {
        val failed = plan.workouts.filter { w ->
            runSteps(w).any { it.pace == null || it.hr == null } || w.steps.isEmpty()
        }.map { it.week }
        return check(
            "K-10", CheckKind.REQUIREMENT, "Hvert trin har pace og puls fra de aktuelle zoner",
            "Kerneprincip 3", failed,
            "Et trin mangler pace eller puls.",
        )
    }

    private fun k11(): CheckResult {
        val title = "Planen slutter med race-ugen og målløbet som sidste pas"
        val goal = plan.primaryGoal
        if (goal == null || goal.distance == GoalDistance.RUN_LONGER) {
            return CheckResult("K-11", CheckKind.REQUIREMENT, title, "Faser: Skarpning og taper", CheckStatus.MET, reason = "Målet er \"Run longer\" eller intet mål.")
        }
        val last = plan.workouts.maxByOrNull { index(it) }
        val ok = plan.weeks.lastOrNull()?.race == true && last?.type == WorkoutType.RACE
        return check("K-11", CheckKind.REQUIREMENT, title, "Faser: Skarpning og taper", if (ok) emptyList() else listOf(plan.weeks.size), "Sidste uge er ikke race-ugen, eller målløbet er ikke sidste pas.")
    }

    private fun k12(keptChanged: List<Int>): CheckResult = check(
        "K-12", CheckKind.REQUIREMENT, "Gennemførte pas og pas før genberegningens start er uændrede",
        "– (planens integritet, R-92)", keptChanged.distinct(),
        "Et pas, der skulle bevares, er ændret.",
    )

    // --- Mål -----------------------------------------------------------------------------------------------------------

    private fun k20(): CheckResult {
        val failed = plan.weeks.filter { it.phase != Phase.SHARPENING && !it.race }.filter { week ->
            val inWeek = plan.workouts.filter { it.week == week.number }
            val threshold = inWeek.any { it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO }
            val speed = inWeek.any { it.type == WorkoutType.SPEED || it.type == WorkoutType.TEST_RACE }
            val long = inWeek.any { it.type == WorkoutType.LONG_RUN }
            val strides = inWeek.any(::hasStrides)
            !(threshold && speed && long && strides)
        }.map { it.number }
        return check(
            "K-20", CheckKind.GOAL, "Diamant: threshold, speed, long run og strides hver uge i den generelle fase",
            "Kerneprincip 2; Faser: Generel fase", failed,
            "Ugen mangler threshold/tempo, speed, long run eller strides.",
        )
    }

    private fun k21(): CheckResult = CheckResult(
        "K-21", CheckKind.GOAL, "Racepace introduceres tidligt i lav dosis", "Faser: Generel fase", CheckStatus.NOT_MET,
        reason = "Der findes endnu ingen definitioner af pas i racepace (R-54).",
    )

    private fun k22(): CheckResult {
        val sharpening = plan.weeks.filter { it.phase == Phase.SHARPENING }.map { it.number }
        val title = "Fra generelt til specifikt: hvert racespecifikt pas ligner løbet mere end det forrige"
        return if (sharpening.isEmpty()) {
            CheckResult("K-22", CheckKind.GOAL, title, "Kerneprincip 1; Faser: Racespecifik fase", CheckStatus.NOT_MEASURED, reason = "Planen har ingen skarpning.")
        } else {
            CheckResult(
                "K-22", CheckKind.GOAL, title, "Kerneprincip 1; Faser: Racespecifik fase", CheckStatus.NOT_MET, sharpening,
                "Der findes endnu ingen definitioner af racespecifikke pas, så skarpningen bruger pasene fra den generelle fase (R-54).",
            )
        }
    }

    private fun k23(): CheckResult {
        val failed = intensity().filter { it.belowLt1Percent < (PlanRules.MIN_SHARE_BELOW_LT1 * 100).roundToInt() }.map { it.week }
        return check(
            "K-23", CheckKind.GOAL, "Mindst ${percent(PlanRules.MIN_SHARE_BELOW_LT1)} af ugens km er under LT1",
            "Intensitetsfordeling og dosering", failed,
            "Andelen af ugens km i restitutions- og easy/long-zonen er under ${percent(PlanRules.MIN_SHARE_BELOW_LT1)}.",
        )
    }

    private fun k24(): CheckResult {
        val title = "Taper: volumen ned, intensitet bevaret"
        val raceWeek = plan.weeks.lastOrNull()?.takeIf { it.race }
            ?: return CheckResult("K-24", CheckKind.GOAL, title, "Faser: Skarpning og taper", CheckStatus.NOT_MEASURED, reason = "Planen har ingen race-uge.")
        val before = plan.weeks.getOrNull(plan.weeks.size - 2)
        val lower = before == null || (raceWeek.volume ?: BigDecimal.ZERO) < (before.volume ?: BigDecimal.ZERO)
        val quality = plan.workouts.any { it.week == raceWeek.number && it.type in QUALITY && it.type != WorkoutType.RACE }
        return check("K-24", CheckKind.GOAL, title, "Faser: Skarpning og taper", if (lower && quality) emptyList() else listOf(raceWeek.number), "Race-ugen har ikke lavere volumen end ugen før, eller den har intet kvalitetspas.")
    }

    private fun k25(): CheckResult {
        val failed = plan.weeks.filter { week -> plan.workouts.count { it.week == week.number && hasStrides(it) } < PlanRules.MIN_STRIDES_PER_WEEK }.map { it.number }
        return check(
            "K-25", CheckKind.GOAL, "Strides mindst ${PlanRules.MIN_STRIDES_PER_WEEK} gange pr. uge",
            "Faser: Racespecifik fase", failed,
            "Ugen har færre end ${PlanRules.MIN_STRIDES_PER_WEEK} pas med strides.",
        )
    }

    private fun k26(): CheckResult {
        val goal = plan.primaryGoal
        val goalKm = goal?.let { it.distance.km ?: it.distanceInKm }
        val title = "Testløb i de sidste 8 uger er ikke længere end målløbet"
        if (goal == null || goalKm == null) {
            return CheckResult("K-26", CheckKind.GOAL, title, "Faser: Skarpning og taper", CheckStatus.NOT_MEASURED, reason = "Målet har ingen distance.")
        }
        val failed = testRaces.filter { race ->
            val km = race.distance.km ?: return@filter false
            ChronoUnit.DAYS.between(race.date, goal.date) in 0 until 56 && km > goalKm
        }.mapNotNull { race -> plan.dayIndex(race.date).takeIf { it >= 0 }?.let { (it / 7 + 1).toInt() } }
        return check("K-26", CheckKind.GOAL, title, "Faser: Skarpning og taper", failed, "Et testløb i de sidste 8 uger er længere end målløbet.")
    }

    private fun k27(changed: Int?): CheckResult = CheckResult(
        "K-27", CheckKind.GOAL, "Konsistens: en genberegning ændrer så lidt som muligt", "– (står ikke i paradigmet; planens stabilitet)",
        if (changed == null) CheckStatus.NOT_MEASURED else CheckStatus.MET,
        reason = if (changed == null) "Første beregning af planen." else "$changed pas er ændret fra genberegningens start.",
    )

    // --- Intensitet (R-113) --------------------------------------------------------------------------------------------

    private fun intensity(): List<WeekIntensity> = plan.weeks.map { week ->
        val km = linkedMapOf<String?, Double>()
        for (w in plan.workouts.filter { it.week == week.number }) {
            for ((step, times) in flatSteps(w)) km.merge(step.zone, stepKm(step) * times, Double::plus)
        }
        val total = km.values.sum()
        val below = km.filterKeys { it in BELOW_LT1 }.values.sum()
        WeekIntensity(
            week.number,
            ZONE_ORDER.filter { it in km }.map { ZoneKm(it, BigDecimal(km.getValue(it)).setScale(1, RoundingMode.HALF_UP)) },
            if (total > 0) (below / total * 100).roundToInt() else 0,
        )
    }

    private fun stepKm(step: Step): Double = distance(step) ?: (seconds(step)?.let { it / paceMid(step) } ?: 0.0)

    private fun paceMid(step: Step): Double {
        val values = PACE.findAll(step.pace.orEmpty()).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        return when {
            values.isEmpty() -> zones.ltPace + 135.0
            values.size == 1 -> values[0].toDouble()
            else -> (values[0] + values[1]) / 2.0
        }
    }

    // --- Hjælpere -----------------------------------------------------------------------------------------------------

    private fun check(id: String, kind: CheckKind, title: String, paradigm: String, failedWeeks: List<Int>, reason: String) =
        if (failedWeeks.isEmpty()) {
            CheckResult(id, kind, title, paradigm, CheckStatus.MET)
        } else {
            CheckResult(id, kind, title, paradigm, CheckStatus.NOT_MET, failedWeeks.distinct().sorted(), reason)
        }

    private fun hard(i: Int): Boolean = byDay[i].orEmpty().any { it.type in QUALITY }

    private fun index(w: Workout): Int = (w.week - 1) * 7 + w.day

    private fun qualityMinutes(week: Int): Int =
        plan.workouts.filter { it.week == week && (it.type == WorkoutType.SPEED || it.type == WorkoutType.THRESHOLD || it.type == WorkoutType.TEMPO) }.sumOf { it.totalTime ?: 0 }

    private fun matches(type: WorkoutType, focus: TrainingFocus?): Boolean = when (type) {
        WorkoutType.TEST_RACE, WorkoutType.RACE, WorkoutType.MORNING_RUN -> true
        // Et roligt løb kan erstatte et kvalitetspas efter et løb eller ved en rettelse (R-71, R-96).
        WorkoutType.EASY -> true
        WorkoutType.SPEED -> focus == TrainingFocus.SPEED
        WorkoutType.THRESHOLD, WorkoutType.TEMPO -> focus == TrainingFocus.THRESHOLD_TEMPO
        WorkoutType.LONG_RUN -> focus == TrainingFocus.LONG_RUN
    }

    private fun raceDistance(race: Workout): GoalDistance? {
        val text = "${race.title} ${race.variant.orEmpty()}"
        return when {
            race.definition == "Training-MileTest.md" || text.contains("Mile", ignoreCase = true) -> GoalDistance.ONE_MILE
            text.contains("Halvmaraton") || text.contains("Half marathon") -> GoalDistance.HALF_MARATHON
            text.contains("10 km") -> GoalDistance.TEN_KM
            text.contains("5 km") -> GoalDistance.FIVE_KM
            else -> null
        }
    }

    companion object {
        /** Kvalitetspas (Plan-regler.md, Begreber). */
        val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO, WorkoutType.TEST_RACE, WorkoutType.RACE)

        private val BELOW_LT1 = setOf(ZoneName.RECOVERY.name, ZoneName.EASY_LONG.name)
        private val ZONE_ORDER: List<String?> = ZoneName.entries.map { it.name } + listOf(null)
        private val PACE = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])""")
        private val TIME = Regex("""^(\d+):(\d{2})(?::(\d{2}))?$""")
        private val DISTANCE = Regex("""^(\d+(?:[.,]\d+)?)\s*(m|km)$""")

        /** Km i threshold og korte threshold-stykker i [workout] (K-02, R-53). */
        fun thresholdKm(workout: Workout): Double = flatSteps(workout)
            .filter { (step, _) -> step.zone == ZoneName.THRESHOLD.name || step.zone == ZoneName.SHORT_THRESHOLD_PIECES.name }
            .sumOf { (step, times) -> times * (distance(step) ?: (seconds(step)?.let { s -> s / midOf(step) } ?: 0.0)) }

        private fun midOf(step: Step): Double {
            val values = PACE.findAll(step.pace.orEmpty()).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
            return if (values.size >= 2) (values[0] + values[1]) / 2.0 else values.firstOrNull()?.toDouble() ?: 300.0
        }

        /** Alle Garmin-trin med det antal gange, de løbes (en gentagelses trin [repeat] gange). */
        private fun flatSteps(workout: Workout): List<Pair<Step, Int>> = workout.steps.flatMap { step ->
            if (step.steps != null) step.steps.map { it to (step.repeat ?: 1) } else listOf(step to 1)
        }

        private fun runSteps(workout: Workout): List<Step> = flatSteps(workout).map { it.first }.filter { it.kind != null }

        private fun hasStrides(workout: Workout): Boolean = workout.steps.any { it.note == "Strides" } ||
            workout.steps.any { step -> step.steps.orEmpty().any { it.note?.startsWith("Stride") == true } }

        private fun distance(step: Step): Double? = DISTANCE.matchEntire(step.duration.orEmpty().trim())?.let { m ->
            m.groupValues[1].replace(',', '.').toDouble() / if (m.groupValues[2] == "m") 1000.0 else 1.0
        }

        private fun seconds(step: Step): Double? = TIME.matchEntire(step.duration.orEmpty().trim())?.let { m ->
            val (a, b, c) = m.destructured
            if (c.isEmpty()) a.toInt() * 60.0 + b.toInt() else a.toInt() * 3600.0 + b.toInt() * 60 + c.toInt()
        }

        private fun percent(share: Double) = "${(share * 100).roundToInt()} %"
    }
}
