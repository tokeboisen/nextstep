package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * AGG-03 "Training plan" med sine workouts (AGG-02 "Workout"), som EVT-02 "Training plan updated" gemmer.
 *
 * [id] er feltet Training plan på hver workout (f.eks. "5k-2026"). [primaryGoal] er atletens primære mål (Manage goals,
 * Feature-006), som SVC-01 "Training plan engine" sidst har beregnet training planen efter; den importerede training plan
 * har intet mål, før SVC-01 har beregnet den.
 */
data class TrainingPlan(
    val id: String,
    /** Primary goal (CMD-02); null i den importerede training plan og for en atlet uden primært mål. */
    val primaryGoal: PrimaryGoal? = null,
    /** Start: mandag i uge 1. */
    val start: LocalDate,
    val blocks: List<Block>,
    val weeks: List<Week>,
    /** Footnote: teksten under ugen i filteret Week. */
    val footnote: String? = null,
    /** Closing message: vises i filteret Today, når training planen er gennemført. */
    val closingMessage: ClosingMessage? = null,
    /** AGG-02 "Workout": alle workouts i training planen. Hver har sit eget ID (Feature-003). */
    val workouts: List<Workout>,
    /** Quality report: resultatet af paradigme-tjekkene (Plan-regler.md, R-110); null i den importerede udgave. */
    val qualityReport: QualityReport? = null,
) {
    /** Sidste dag i training planen: søndag i sidste uge. (En funktion, så den ikke gemmes i EVT-02.) */
    fun end(): LocalDate = start.plusDays(weeks.size * 7L - 1)

    fun dateOf(week: Int, day: Int): LocalDate = start.plusDays((week - 1) * 7L + day)

    /** Dagens nummer fra Start (0 = mandag i uge 1); negativ før Start. */
    fun dayIndex(date: LocalDate): Long = ChronoUnit.DAYS.between(start, date)

    fun workout(id: String): Workout? = workouts.firstOrNull { it.id == id }

    /**
     * Workouten på en dag. Feature-003 tillader flere workouts på en dag, men filtrene Week og Workout i
     * Feature-004 viser én pr. dag (route #/workout/<week>/<day>), så den første bruges.
     */
    fun workoutOn(week: Int, day: Int): Workout? = workouts.firstOrNull { it.week == week && it.day == day }
}

/**
 * AGG-03's Primary goal: målet fra Manage goals (Feature-006 AGG-01), som training planen er beregnet efter. Distance,
 * [distanceInKm] (kun for en distance i km) og Date. Target time er ikke med: den bruges aldrig til paces (Feature-006).
 */
data class PrimaryGoal(val distance: GoalDistance, val distanceInKm: BigDecimal? = null, val date: LocalDate)

/** Blocks › Number og Blocks › Name. */
data class Block(val number: Int, val name: String)

/**
 * Weeks › Number, Block, Phase, Role, Volume (km), Deload, Race og Label. [phase] og [role] sættes, når motoren bygger
 * training planen efter Plan-regler.md; de er null i den importerede 5k-2026.
 */
data class Week(
    val number: Int,
    val block: Int,
    val volume: BigDecimal? = null,
    val deload: Boolean = false,
    val race: Boolean = false,
    val label: String? = null,
    val phase: Phase? = null,
    val role: WeekRole? = null,
)

/** Weeks › Phase: generel fase eller skarpning (Plan-regler.md, R-14). */
enum class Phase { GENERAL, SHARPENING }

/** Weeks › Role: ugens rolle (Plan-regler.md, Begreber), som varianterne vælges efter (R-52). */
enum class WeekRole { RUN_IN, LOAD_1, LOAD_2, LOAD_3, DELOAD, RACE_WEEK }

/** Closing message: overskrift og tekst. */
data class ClosingMessage(val title: String, val text: String)

/**
 * AGG-02 "Workout" (Feature-003): hvad atleten skal løbe på en dag, med trinene, der tastes ind i Garmin.
 *
 * [id] er workoutens eget ID (Feature-003: "Each workout has its own ID"). Completion hører til ID'et
 * (Feature-004), så den overlever en genberegning af training planen.
 */
data class Workout(
    val id: String,
    val week: Int,
    /** Ugedagen fra 0 (mandag) til 6 (søndag). */
    val day: Int,
    val type: WorkoutType,
    val title: String,
    val level: String? = null,
    val purpose: String,
    val summary: String,
    /** Total time i minutter; tom for et race, der har en måltid i stedet. */
    val totalTime: Int? = null,
    /** Måltid for et race, f.eks. "~21:15" (Feature-004: "target time for a race"). */
    val targetTime: String? = null,
    /** Distance i km. */
    val distance: BigDecimal? = null,
    val pace: String,
    val hr: String,
    val controlRules: List<String> = emptyList(),
    val splits: Splits? = null,
    val garminNote: String? = null,
    val steps: List<Step>,
    /** Definition: definitionsfilen, workouten er bygget efter (f.eks. "Training-Pyramid.md"); null i den importerede 5k-2026. */
    val definition: String? = null,
    /** Variant: varianten i definitionsfilens tabel (f.eks. "2-4-6-4-2"). */
    val variant: String? = null,
) {
    /**
     * Antal Garmin-trin: et trin i en gentagelse tælles én gang, ikke én gang pr. gentagelse
     * (Feature-004, VIEW-01). (En funktion, så den ikke gemmes i EVT-02.)
     */
    fun garminSteps(): Int = steps.sumOf { step -> step.steps?.size ?: 1 }
}

/**
 * Workout-typerne i Feature-004: Speed, Threshold, Tempo, Long run, Easy, Test race, Race og Morning run.
 * Ingen styrketræning (Feature-003/Feature-004: "running only").
 */
enum class WorkoutType { SPEED, THRESHOLD, TEMPO, LONG_RUN, EASY, TEST_RACE, RACE, MORNING_RUN }

/** Splits: overskrift og rækker med distance og tid. */
data class Splits(val label: String, val rows: List<Split>)

data class Split(val distance: String, val time: String)

/**
 * Steps › Number, Kind, Duration, Repeat, Zone, Garmin target, Pace, HR og Note.
 *
 * Et trin er enten et enkelt Garmin-trin (kind, duration, pace, hr og garminTarget) eller en gentagelse
 * ([repeat] gange [steps]). En gentagelse indeholder aldrig en anden gentagelse, som i Garmin.
 * [number] er trinets nummer i Garmin; trin inde i en gentagelse har intet nummer.
 */
data class Step(
    val number: Int? = null,
    val kind: StepKind? = null,
    /** Varighed som tid ("15:00") eller distance ("400 m"). */
    val duration: String? = null,
    val repeat: Int? = null,
    val zone: String? = null,
    val garminTarget: GarminTarget? = null,
    val pace: String? = null,
    val hr: String? = null,
    val note: String? = null,
    val steps: List<Step>? = null,
)

/** Garmin-trinenes typer: Warm-up, Run, Recovery, Rest og Cool-down (Feature-004). */
enum class StepKind { WARM_UP, RUN, RECOVERY, REST, COOL_DOWN }

/** Feltet, der er målet i Garmin; det andet er kontrol. NONE: hverken pace eller HR kan være mål. */
enum class GarminTarget { PACE, HR, NONE }
