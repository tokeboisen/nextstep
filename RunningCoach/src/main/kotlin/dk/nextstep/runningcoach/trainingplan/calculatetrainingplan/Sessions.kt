package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.roundToInt

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * Et niveau: zone, pace og puls, som et trin løbes i. [paceMid] er midten af pacen i sekunder pr. km og bruges til at
 * regne trinets tid og distance ud.
 */
data class Level(val zone: ZoneName?, val pace: String, val paceMid: Double, val hr: String)

/**
 * Niveauerne fra atletens aktuelle zoner (Feature-002; Athlete-zones.md). Definitionsfilerne angiver alle niveauer
 * relativt til LT pace og LT HR, så pace og puls altid kommer fra aktuel form, aldrig fra målpace (K-10).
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

    /** En pace fra LT pace + [from] til LT pace + [to] sekunder. */
    private fun pace(from: Int, to: Int) = "${time(ltPace + from)}–${time(ltPace + to)}"

    private fun mid(from: Int, to: Int) = ltPace + (from + to) / 2.0

    /** Easy/long: opvarmning, rolige løb og long run (LT pace + 1:00 til + 1:30). */
    val easy get() = Level(ZoneName.EASY_LONG, pace(60, 90), mid(60, 90), hrText(hr(ZoneName.EASY_LONG)))

    /** Restitutionszonen: nedløb og morgenløb. */
    val recovery get() = Level(ZoneName.RECOVERY, pace(105, 135), mid(105, 135), hrText(hr(ZoneName.RECOVERY)))

    /** Jog-pauser i restitutionszonen. */
    val jog get() = Level(ZoneName.RECOVERY, pace(120, 150), mid(120, 150), hrText(hr(ZoneName.RECOVERY)))

    /** Gang eller stående hvile mellem blokke. */
    val walk get() = Level(ZoneName.RECOVERY, "Gang/stå", ltPace + 300.0, hrText(hr(ZoneName.RECOVERY)))

    /** Gang eller let jog efter en stride. */
    val walkOrJog get() = Level(ZoneName.RECOVERY, "Gang/let jog", ltPace + 200.0, hrText(hr(ZoneName.RECOVERY)))

    val subThreshold get() = Level(ZoneName.SUB_THRESHOLD, pace(5, 10), mid(5, 10), hrText(hr(ZoneName.SUB_THRESHOLD)))

    val threshold get() = Level(ZoneName.THRESHOLD, pace(-5, 5), mid(-5, 5), hrText(hr(ZoneName.THRESHOLD)))

    /** Korte threshold-stykker (2′): LT pace − 10–15″. Pulsen når ikke LT-puls på 2′. */
    val shortPieces get() = Level(ZoneName.SHORT_THRESHOLD_PIECES, pace(-15, -10), mid(-15, -10), "Når ikke LT-puls på 2′")

    /** Tempo: sub-threshold-pace og puls fra sub-threshold op til lige under LT-puls (Training-Tempo.md). */
    val tempo get() = subThreshold.copy(hr = "${hr(ZoneName.SUB_THRESHOLD).from}–${ltHr - 1} (Z4, under $ltHr)")

    /** 400 m i sub-threshold: én pace (LT pace + 10″), som alle stykker løbes i. */
    val subThreshold400 get() = Level(ZoneName.SUB_THRESHOLD, time(ltPace + 10), ltPace + 10.0, "${hrText(hr(ZoneName.SUB_THRESHOLD))} (Z4, under $ltHr)")

    /** 400 m i threshold: LT pace. */
    val threshold400 get() = Level(ZoneName.THRESHOLD, time(ltPace), ltPace.toDouble(), "${hrText(hr(ZoneName.THRESHOLD))} (Z4, op mod $ltHr)")

    /** Stride: hurtigt og afslappet, ikke sprint (LT pace − 30–45″). */
    val stride get() = Level(null, "Hurtigt og afslappet (~${pace(-44, -29)})", mid(-44, -29), "Styres ikke – stiger kort")

    /** 10-20-30: 30″ let jog, 20″ moderat (typisk LT pace + 20–45″) og 10″ næsten maksimal sprint. */
    val jog30 get() = jog.copy(zone = null, hr = "Styres ikke på 30″")
    val moderate20 get() = Level(null, pace(21, 46), mid(21, 46), "Styres ikke på 20″")
    val sprint10 get() = Level(ZoneName.OVER_LT2, "<${time(ltPace - 15)} – næsten maks", ltPace - 40.0, "Over LT-puls (>$ltHr)")

    /** Racepace: den forudsagte tid for [km] ud fra LT pace (VDOT, Feature-006) fordelt jævnt. */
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

/** Et trin i et pas, før det bliver et Garmin-trin: varighed som tid ([seconds]) eller distance ([meters]). */
private data class Part(
    val kind: StepKind,
    val level: Level,
    val note: String,
    val target: GarminTarget,
    val seconds: Int? = null,
    val meters: Int? = null,
) {
    fun seconds(): Double = seconds?.toDouble() ?: (checkNotNull(meters) / 1000.0 * level.paceMid)
    fun km(): Double = meters?.let { it / 1000.0 } ?: (checkNotNull(seconds) / level.paceMid)
    fun duration(): String = seconds?.let(Levels::time) ?: distance(checkNotNull(meters))

    private fun distance(meters: Int): String =
        if (meters >= 1000 && meters % 100 == 0) "${BigDecimal(meters).movePointLeft(3).stripTrailingZeros().toPlainString().replace('.', ',')} km" else "$meters m"
}

/** En gentagelse af [parts] [times] gange. */
private data class Repeat(val times: Int, val parts: List<Part>, val note: String)

/**
 * Pas-kataloget: hver workout bygges efter sin definitionsfil (Training-*.md) og variant (Plan-regler.md, afsnit 6 og 7)
 * med pace og puls fra atletens zoner ([levels]). [planId] bruges til workoutens faste ID.
 */
class Sessions(private val planId: String, private val levels: Levels) {

    private val ltHr get() = levels.ltHr

    /** Indpakningen i R-60: 15 min opvarmning i easy/long-zonen. */
    private fun warmUp(minutes: Int = 15) = Part(StepKind.WARM_UP, levels.easy, "Rolig start", GarminTarget.HR, seconds = minutes * 60)

    /** Indpakningen i R-60: nedløb i restitutionszonen (10 min efter kvalitetspas, 15 min efter test og løb). */
    private fun coolDown(minutes: Int) = Part(StepKind.COOL_DOWN, levels.recovery, "Rolig – restitutionszonen", GarminTarget.HR, seconds = minutes * 60)

    private fun strides(count: Int) = Repeat(
        count,
        listOf(
            Part(StepKind.RUN, levels.stride, "Stride – hurtigt og afslappet, ikke sprint", GarminTarget.NONE, seconds = 20),
            Part(StepKind.RECOVERY, levels.walkOrJog, "", GarminTarget.NONE, seconds = 60),
        ),
        "Strides",
    )

    // --- Speed: Training-10-20-30.md -------------------------------------------------------------------------------

    fun tenTwentyThirty(week: Int, day: Int, blocks: Int): Workout {
        val items = buildList<Any> {
            add(warmUp())
            for (block in 1..blocks) {
                if (block > 1) add(Part(StepKind.REST, levels.walk, "Gang eller stående hvile", GarminTarget.NONE, seconds = 120))
                add(
                    Repeat(
                        5,
                        listOf(
                            Part(StepKind.RECOVERY, levels.jog30, "Let jog (≈30 %)", GarminTarget.PACE, seconds = 30),
                            Part(StepKind.RUN, levels.moderate20, "Moderat (≈60 %)", GarminTarget.PACE, seconds = 20),
                            Part(StepKind.RUN, levels.sprint10, "Næsten maksimal sprint", GarminTarget.NONE, seconds = 10),
                        ),
                        "Blok $block",
                    ),
                )
            }
            add(coolDown(10))
        }
        return workout(
            week, day, WorkoutType.SPEED, "Training-10-20-30.md", "$blocks blokke",
            title = "$blocks × 10-20-30",
            level = null,
            purpose = "Hæve VO2max og løbsøkonomi med kort, hård intensitet over LT2 – fart og neuromuskulær rekruttering uden belastningen fra lange intervaller.",
            summary = "OP + $blocks×10-20-30 (20″ @${levels.moderate20.pace}), puls op mod $ltHr, 2′ gang + NL",
            pace = levels.moderate20.pace,
            hr = "Op mod $ltHr",
            rules = listOf(
                "Rækkefølgen er 30 → 20 → 10, så sprinten kommer fra fart.",
                "10″ styres på følelse – GPS-pace er upålidelig på 10″.",
                "Pulsen må nærme sig LT-puls ($ltHr) i sidste blok.",
            ),
            items = items,
        )
    }

    // --- Threshold: Training-Pyramid.md og Training-20x400.md; Tempo: Training-Tempo.md ------------------------------

    /** Pyramidens varianter: stykkerne i minutter og jog-pausen i sekunder. */
    enum class Pyramid(val label: String, val pieces: List<Int>, val jogSeconds: Int) {
        P24642("2-4-6-4-2", listOf(2, 4, 6, 4, 2), 90),
        P25852("2-5-8-5-2", listOf(2, 5, 8, 5, 2), 60),
        P2552("2-5-5-2", listOf(2, 5, 5, 2), 90),
        P333("3×3′, 2′ jog", listOf(3, 3, 3), 120),
    }

    /**
     * En pyramide. [threshold] er true: de lange stykker løbes i threshold; ellers i sub-threshold (Training-Pyramid.md,
     * Dosering: over ~10 % løbes 5′ og 8′ som sub-threshold). 2′-stykkerne er korte threshold-stykker; i race-ugens
     * variant (3 × 3′) er alle stykker threshold.
     */
    fun pyramid(week: Int, day: Int, variant: Pyramid, threshold: Boolean): Workout {
        val main = if (threshold || variant == Pyramid.P333) levels.threshold else levels.subThreshold
        val raceWeek = variant == Pyramid.P333
        val items = buildList<Any> {
            add(warmUp())
            variant.pieces.forEachIndexed { i, minutes ->
                if (i > 0) add(Part(StepKind.RECOVERY, levels.jog, "Rolig jog uden stop", GarminTarget.NONE, seconds = variant.jogSeconds))
                val short = minutes == 2 && !raceWeek
                add(
                    Part(
                        StepKind.RUN,
                        if (short) levels.shortPieces else main,
                        if (short) "Kort stykke – hurtigere end de lange" else "Jævnt tempo",
                        GarminTarget.PACE,
                        seconds = minutes * 60,
                    ),
                )
            }
            add(coolDown(10))
        }
        val jog = if (variant.jogSeconds < 120) "${variant.jogSeconds}″ jog" else "${variant.jogSeconds / 60}′ jog"
        return workout(
            week, day, WorkoutType.THRESHOLD, "Training-Pyramid.md", variant.label,
            title = if (raceWeek) "Threshold 3 × 3′" else "Pyramide ${variant.label}",
            level = if (main == levels.threshold) "Threshold" else "Sub-threshold",
            purpose = if (raceWeek) {
                "Vedligehold af threshold i race-ugen – ikke stimulus."
            } else {
                "Hæve LT2 og fartudholdenhed. Kontrolleret hårdt: kunne tale i korte sætninger, aldrig løb til udmattelse."
            },
            summary = if (raceWeek) {
                "OP + 3×3′ @${main.pace}, puls ${main.hr}, $jog + NL"
            } else {
                "OP + ${variant.label} min @${main.pace} (2′ @${levels.shortPieces.pace}), puls ${main.hr}, $jog + NL"
            },
            pace = main.pace,
            hr = main.hr,
            rules = listOf(
                "Pace styrer, puls kontrollerer.",
                "Pulsen må højst nå $ltHr i slutningen af det længste stykke – når den $ltHr tidligt, sænkes tempoet 5″/km resten af passet.",
                "Varme, stærk vind eller kuperet rute: løb på puls, ikke pace.",
            ),
            items = items,
        )
    }

    /** Tempoets varianter: arbejdet i minutter. */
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
                if (i > 0) add(Part(StepKind.RECOVERY, levels.jog, "Rolig jog uden stop", GarminTarget.NONE, seconds = 120))
                add(Part(StepKind.RUN, level, "Jævnt tempo – første km ikke hurtigere end planlagt", GarminTarget.PACE, seconds = minutes * 60))
            }
            add(coolDown(10))
        }
        val work = if (variant.pieces.size == 1) "${variant.pieces[0]} min" else "${variant.pieces.size}×${variant.pieces[0]} min, 2′ jog"
        return workout(
            week, day, WorkoutType.TEMPO, "Training-Tempo.md", variant.label,
            title = "Tempo ${variant.label.substringBefore(",")}",
            level = "Tempo",
            purpose = "Hæve LT2 og evnen til at holde et højt, kontrolleret tempo sammenhængende uden pauser.",
            summary = "OP + $work @${level.pace}, puls ${level.hr.substringBefore(" (")} + NL",
            pace = level.pace,
            hr = level.hr.substringBefore(" ("),
            rules = listOf(
                "Pace styrer, puls kontrollerer.",
                "Pulsen skal blive i Z4 under $ltHr; når den $ltHr, sænkes tempoet 5″/km resten af passet.",
                "Kan planlagt pace ikke holdes de sidste minutter → afslut tempo-delen og løb nedløb.",
                "Varme, stærk vind eller kuperet rute: løb på puls, ikke pace.",
            ),
            items = items,
        )
    }

    /** 20 × 400 m i varianten med [count] stykker. [threshold] er true: stykkerne løbes i LT pace; ellers sub-threshold. */
    fun fourHundreds(week: Int, day: Int, count: Int, threshold: Boolean): Workout {
        val level = if (threshold) levels.threshold400 else levels.subThreshold400
        val items = listOf(
            warmUp(),
            Repeat(
                count,
                listOf(
                    Part(StepKind.RUN, level, "Samme pace på alle stykker", GarminTarget.PACE, meters = 400),
                    Part(StepKind.RECOVERY, levels.jog, "Rolig jog uden stop", GarminTarget.NONE, meters = 200),
                ),
                "$count × 400 m",
            ),
            coolDown(10),
        )
        return workout(
            week, day, WorkoutType.THRESHOLD, "Training-20x400.md", "$count × (400 m + 200 m jog)",
            title = "$count × 400 m",
            level = if (threshold) "Threshold" else "Sub-threshold",
            purpose = "Hæve LT2 og fartudholdenhed via mange korte stykker lige under LT – meget threshold-arbejde med lav mekanisk belastning pr. stykke.",
            summary = "OP + $count×(400 m @${level.pace} + 200 m jog), puls ${level.hr.substringBefore(" (")} + NL",
            pace = level.pace,
            hr = level.hr.substringBefore(" ("),
            rules = listOf(
                "Pace styrer, puls kontrollerer.",
                "Pulsen skal blive i Z4 under $ltHr; når den $ltHr, sænkes tempoet 5″/km resten af passet.",
                "Kan planlagt pace ikke holdes på de sidste stykker → stop passet og notér antal gennemførte.",
            ),
            items = items,
        )
    }

    // --- Long run, Easy og Recovery: Training-LongRun.md, Training-EasyRun.md og Training-Recovery.md ---------------

    fun longRun(week: Int, day: Int, km: Int, short: Boolean): Workout {
        val easy = levels.easy
        val upper = easy.hr.substringAfter("–")
        return workout(
            week, day, WorkoutType.LONG_RUN, "Training-LongRun.md", if (short) "Kort" else "Standard",
            title = "Long run $km km",
            level = null,
            purpose = "Aerob basis under LT1 – kapillarisering, fedtforbrænding og gradvis opbygning af tid på benene.",
            summary = "$km km @${easy.pace}, puls ${easy.hr} + 4×20″ strides",
            pace = easy.pace,
            hr = easy.hr,
            rules = listOf(
                "Pulsen styrer, ikke pacen. Over $upper i længere perioder er gråzone – sæt farten ned.",
                "Varme, stærk vind eller kuperet rute: løb på puls, ikke pace.",
                "Strides skal føles lette og hurtige – ikke udmattende.",
            ),
            items = listOf(
                Part(StepKind.RUN, easy, "Pulsen styrer – over $upper i længere tid: sæt farten ned", GarminTarget.HR, meters = km * 1000),
                strides(4),
            ),
        )
    }

    fun easyRun(week: Int, day: Int, km: Int, short: Boolean): Workout {
        val easy = levels.easy
        val strides = if (short) 4 else 6
        return workout(
            week, day, WorkoutType.EASY, "Training-EasyRun.md", if (short) "Kort" else "Standard",
            title = "Rolig $km km",
            level = null,
            purpose = "Rolig aerob volumen under LT1 – restitution og basis mellem kvalitetspassene.",
            summary = "$km km @${easy.pace}, puls ${easy.hr} + $strides×20″ strides",
            pace = easy.pace,
            hr = easy.hr,
            rules = listOf(
                "Pulsen styrer, ikke pacen; føles det let, løbes der ikke hurtigere.",
                "Varme, stærk vind eller kuperet rute: løb på puls, ikke pace.",
            ),
            items = listOf(Part(StepKind.RUN, easy, "Pulsen styrer", GarminTarget.HR, meters = km * 1000), strides(strides)),
        )
    }

    /**
     * Et valgfrit morgenløb: Training-Recovery.md (variant "Morgenløb kort") på en recovery-dag, eller
     * Training-EasyRun.md (variant "Sekundært pas") som andet pas på en dag med et hovedpas.
     */
    fun morningRun(week: Int, day: Int, secondary: Boolean): Workout {
        val level = levels.recovery
        return workout(
            week, day, WorkoutType.MORNING_RUN,
            if (secondary) "Training-EasyRun.md" else "Training-Recovery.md",
            if (secondary) "Sekundært pas" else "Morgenløb kort",
            title = "Morgenløb (valgfrit)",
            level = null,
            purpose = "Valgfri ekstra aerob volumen i restitutionszonen.",
            summary = "15 min @${level.pace}, puls ${level.hr}",
            pace = level.pace,
            hr = level.hr,
            rules = listOf("Det første, der skæres ved træthed."),
            items = listOf(Part(StepKind.RUN, level, "Pulsen styrer", GarminTarget.HR, seconds = 15 * 60)),
        )
    }

    // --- Testløb og målløb: Training-MileTest.md, Training-5KTest.md og Training-Race.md ----------------------------

    fun mileTest(week: Int, day: Int, goal: Boolean): Workout {
        val km = 1.609344
        val race = levels.race(km, "Styres ikke – mod max")
        return workout(
            week, day, if (goal) WorkoutType.RACE else WorkoutType.TEST_RACE, "Training-MileTest.md", "Standard",
            title = TrainingPlanImport.MILE_TEST,
            level = "Test",
            purpose = "Måle aktuel form med et maksimalt løb over 1 mile og give grundlag for at opdatere LT-pace.",
            summary = "OP + 4×20″ strides + 1609 m maksimalt (~${Levels.time(levels.predictedTime(km))}, @${race.pace}), puls styres ikke + NL",
            pace = race.pace,
            hr = race.hr,
            rules = listOf(
                "Pace styrer i starten (splits pr. 400 m), derefter følelse; pulsen bruges ikke til styring.",
                "Afbryd ved smerte i sener eller led – en test er ikke værd at blive skadet for.",
            ),
            items = listOf(
                warmUp(),
                strides(4),
                Part(StepKind.RUN, race, "Maksimalt og jævnt – første 400 m ikke hurtigere end planlagt", GarminTarget.NONE, meters = 1609),
                coolDown(15),
            ),
            targetTime = "~${Levels.time(levels.predictedTime(km))}",
        )
    }

    /**
     * Et løb over [km] (testløb eller målløb). Målløbet på 5 km følger Training-5KTest.md; andre løb Training-Race.md
     * med varianten for distancen.
     */
    fun race(week: Int, day: Int, km: Double, name: String, goal: Boolean): Workout {
        val halfMarathon = km > 15
        val hr = when {
            km <= 5.0 -> "Styres ikke"
            halfMarathon -> "Lidt under LT-puls ($ltHr) – kontrol"
            else -> "Omkring LT-puls ($ltHr) – kontrol"
        }
        val race = levels.race(km, hr)
        val fiveKmTest = goal && km == 5.0
        val definition = if (fiveKmTest) "Training-5KTest.md" else "Training-Race.md"
        val variant = when {
            fiveKmTest -> "Standard"
            halfMarathon -> "Halvmaraton"
            km == 5.0 -> "5 km"
            km == 10.0 -> "10 km"
            else -> "Manuel distance"
        }
        val predicted = Levels.time(levels.predictedTime(km))
        val strides = if (halfMarathon) 2 else 4
        return workout(
            week, day, if (goal) WorkoutType.RACE else WorkoutType.TEST_RACE, definition, variant,
            title = if (fiveKmTest) TrainingPlanImport.FIVE_KM_TEST else if (goal) "Målløb: $name" else "Testløb: $name",
            level = "Race",
            purpose = if (goal) {
                "Løbe så hurtigt som muligt over distancen og måle effekten af planen."
            } else {
                "Måle aktuel form og fungere som racespecifik træning undervejs i planen."
            },
            summary = "OP + $strides×20″ strides + $name @${race.pace} (~$predicted), puls ${hr.lowercase()} + NL",
            pace = race.pace,
            hr = hr,
            rules = listOf(
                "Første km må ikke løbes hurtigere end forventet racepace.",
                "Varme, stærk vind eller kuperet rute: justér forventet tid i stedet for at presse pacen.",
                "Afbryd ved smerte i sener eller led – et løb er ikke værd at blive skadet for.",
            ),
            items = listOf(
                warmUp(if (halfMarathon) 10 else 15),
                strides(strides),
                Part(StepKind.RUN, race, "Jævnt fordelt – første km ikke hurtigere end planlagt", GarminTarget.NONE, meters = (km * 1000).roundToInt()),
                coolDown(15),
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
                else -> error("Ukendt trin: $item")
            }
        }
        val km = parts.sumOf { it.km() }
        val minutes = parts.sumOf { it.seconds() } / 60
        var number = 0
        val steps = items.map { item ->
            when (item) {
                is Part -> step(item).copy(number = ++number)
                is Repeat -> Step(number = ++number, repeat = item.times, note = item.note, steps = item.parts.map(::step))
                else -> error("Ukendt trin: $item")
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
        garminTarget = part.target,
        pace = part.level.pace,
        hr = part.level.hr,
        note = part.note.ifBlank { null },
    )
}
