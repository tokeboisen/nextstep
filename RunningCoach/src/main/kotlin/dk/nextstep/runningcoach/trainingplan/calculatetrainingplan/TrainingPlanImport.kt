package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Importerer det nuværende program som den første training plan (Feature-001, reglen om den foruddefinerede
 * atlet: "The current training plan 5k-2026 is imported as the first training plan until the Training plan
 * engine (Feature-003) can build one").
 *
 * Ved opstart: findes der ingen training plan, gemmes seed-filen som Feature-003 EVT-02 "Training plan
 * updated" for den foruddefinerede atlet. Hver workout får et nyt, fast ID, som gemmes i eventet, så completions
 * bevares, når training planen senere genberegnes.
 *
 * Den importerede udgave er grundlaget, når SVC-01 "Training plan engine" genberegner training planen (resolved
 * question 9): programmet er lavet efter zonerne i [BASIS_LT_HR], [BASIS_LT_PACE] og [BASIS_MAX_HR].
 */
@Component
class TrainingPlanImport(
    private val trainingPlans: TrainingPlans,
    private val jsonMapper: JsonMapper,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments) {
        importIfNoTrainingPlan()
    }

    /** Importerer seed-filen, hvis der ingen training plan er. Returnerer true, hvis den blev importeret. */
    fun importIfNoTrainingPlan(): Boolean {
        if (trainingPlans.any()) return false
        val trainingPlan = seedTrainingPlan()
        try {
            trainingPlans.record(trainingPlan, expectedVersion = 0, athlete = Athletes.PREDEFINED)
        } catch (e: WrongExpectedVersionException) {
            // En anden instans importerede den samtidig.
            return false
        }
        log.info("Training plan {} importeret med {} workouts", trainingPlan.id, trainingPlan.workouts.size)
        return true
    }

    /** Seed-filen som training plan. Hvert kald giver workouts nye ID'er. */
    fun seedTrainingPlan(): TrainingPlan =
        ClassPathResource(SEED).inputStream.use { jsonMapper.readValue(it, SeedPlan::class.java) }.toTrainingPlan()

    companion object {
        const val SEED = "seed/training-plan-5k-2026.json"

        /** Den importerede training plans ID (seed-filens id). */
        const val SEED_ID = "5k-2026"

        /**
         * Zonerne, programmet 5k-2026 er lavet efter: LT HR 169, LT pace 4:29/km og max HR 189 (Athlete-zones.md,
         * "Værdier pr. programstart 2026-09-28"). Workouternes pace og HR står i seed-filen ud fra dem.
         */
        const val BASIS_LT_HR = 169
        const val BASIS_LT_PACE = 269
        const val BASIS_MAX_HR = 189

        /** Den importerede mile-test (Training-MileTest.md) og 5 km-test (Training-5KTest.md, programmets løb). */
        const val MILE_TEST = "Mile-test"
        const val FIVE_KM_TEST = "5 km-test"
        private val log = LoggerFactory.getLogger(TrainingPlanImport::class.java)
    }
}

// Seed-filens format er det gamle web-programs PROGRAM-objekt (WebApp/ApplicationStructure.md, afsnit 6).
// Her oversættes det til modellens navne (AGG-03 Training plan og AGG-02 Workout i Feature-003).
// Programmets titel bruges ikke: AGG-03 har ingen titel.

internal data class SeedPlan(
    val id: String,
    val start: LocalDate,
    val blocks: Map<String, String>,
    val weeks: List<SeedWeek>,
    val footer: String? = null,
    val end: SeedEnd? = null,
) {
    fun toTrainingPlan() = TrainingPlan(
        id = id,
        start = start,
        blocks = blocks.map { (number, name) -> Block(number.toInt(), name) }.sortedBy { it.number },
        weeks = weeks.map { Week(it.n, it.b, it.km, it.dl, it.race, it.label) },
        footnote = footer,
        closingMessage = end?.let { ClosingMessage(it.title, it.text) },
        workouts = weeks.flatMap { week ->
            week.days.mapIndexedNotNull { day, workout -> workout?.toWorkout(week.n, day) }
        },
    )
}

internal data class SeedWeek(
    val n: Int,
    val b: Int,
    val km: BigDecimal? = null,
    val dl: Boolean = false,
    val race: Boolean = false,
    val label: String? = null,
    val days: List<SeedWorkout?>,
)

internal data class SeedEnd(val title: String, val text: String)

internal data class SeedWorkout(
    val kind: String,
    val title: String,
    val time: Int? = null,
    val timeLabel: String? = null,
    val km: BigDecimal? = null,
    val level: String? = null,
    val pace: String,
    val hr: String,
    val sum: String,
    val purpose: String,
    val split: SeedSplit? = null,
    val steps: List<SeedStep>,
    val garmin: String? = null,
    val rules: List<String> = emptyList(),
) {
    fun toWorkout(week: Int, day: Int) = Workout(
        id = UUID.randomUUID().toString(),
        week = week,
        day = day,
        type = when (kind) {
            "speed" -> WorkoutType.SPEED
            "thr" -> WorkoutType.THRESHOLD
            "tempo" -> WorkoutType.TEMPO
            "long" -> WorkoutType.LONG_RUN
            "easy" -> WorkoutType.EASY
            "test" -> WorkoutType.TEST_RACE
            "race" -> WorkoutType.RACE
            "morning" -> WorkoutType.MORNING_RUN
            else -> throw IllegalArgumentException("Ukendt workout-type '$kind' i uge $week, dag $day")
        },
        title = title,
        level = level,
        purpose = purpose,
        summary = sum,
        totalTime = time,
        targetTime = timeLabel,
        distance = km,
        pace = pace,
        hr = hr,
        controlRules = rules,
        splits = split?.let { s -> Splits(s.label, s.rows.map { Split(distance = it[0], time = it[1]) }) },
        garminNote = garmin?.ifBlank { null },
        steps = steps.mapIndexed { i, step -> step.toStep(number = i + 1) },
    )
}

internal data class SeedSplit(val label: String, val rows: List<List<String>>)

internal data class SeedStep(
    val kind: String? = null,
    val dur: String? = null,
    val pace: String? = null,
    val hr: String? = null,
    val note: String? = null,
    val tgt: String? = null,
    val repeat: Int? = null,
    val steps: List<SeedStep>? = null,
) {
    fun toStep(number: Int?): Step =
        if (repeat != null) {
            require(steps.orEmpty().none { it.repeat != null }) { "En gentagelse må ikke indeholde en anden gentagelse" }
            Step(number = number, repeat = repeat, note = note?.ifBlank { null }, steps = steps.orEmpty().map { it.toStep(null) })
        } else {
            Step(
                number = number,
                kind = when (kind) {
                    "warm" -> StepKind.WARM_UP
                    "run" -> StepKind.RUN
                    "rec" -> StepKind.RECOVERY
                    "rest" -> StepKind.REST
                    "cool" -> StepKind.COOL_DOWN
                    else -> throw IllegalArgumentException("Ukendt trin-type '$kind'")
                },
                duration = dur,
                // Garmin-målet er pace, når intet andet er angivet (S() i det gamle program).
                garminTarget = when (tgt ?: "pace") {
                    "pace" -> GarminTarget.PACE
                    "hr" -> GarminTarget.HR
                    "none" -> GarminTarget.NONE
                    else -> throw IllegalArgumentException("Ukendt Garmin-mål '$tgt'")
                },
                pace = pace,
                hr = hr,
                note = note?.ifBlank { null },
            )
        }
}
