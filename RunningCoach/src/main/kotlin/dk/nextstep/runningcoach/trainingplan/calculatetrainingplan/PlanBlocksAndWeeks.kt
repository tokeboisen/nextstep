package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import java.math.BigDecimal
import java.math.RoundingMode

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * CMD-02 "Plan blocks and weeks" → AGG-03 "Training plan" i første version (resolved question 9): blokke, faser,
 * deload-uger og race-ugen bygges ikke fra bunden, men er den importerede training plans. CMD-02 sætter Primary goal og
 * markerer testløbsugerne:
 *
 * - Primary goal er atletens primære mål fra Manage goals (Feature-006).
 * - En uge, der har fået et testløb, den importerede uge ikke havde, får testløbets titel som Label; en uge, der har mistet
 *   sit importerede testløb, får ingen Label. Andre uger beholder deres Label.
 * - Volume er summen af ugens workouts' distance uden morgenløb, rundet til hele km (resolved question 4: "the week volume
 *   is the sum of the workouts' distances without morning runs"), så den følger med, når CMD-01 flytter workouts.
 */
object PlanBlocksAndWeeks {

    /**
     * AGG-03 med [workouts] (CMD-01) og [primaryGoal]. Uger før [fromWeek] er dem i [current], som de er; fra [fromWeek]
     * planlægges de ud fra [imported].
     */
    fun plan(imported: TrainingPlan, current: TrainingPlan, primaryGoal: PrimaryGoal?, workouts: List<Workout>, fromWeek: Int): TrainingPlan =
        imported.copy(
            primaryGoal = primaryGoal,
            weeks = imported.weeks.map { week ->
                if (week.number < fromWeek) current.weeks.firstOrNull { it.number == week.number } ?: week else week(imported, week, workouts)
            },
            workouts = workouts,
        )

    private fun week(imported: TrainingPlan, week: Week, workouts: List<Workout>): Week {
        val inWeek = workouts.filter { it.week == week.number }
        val testRaces = inWeek.filter { it.type == WorkoutType.TEST_RACE }.map { it.title }
        val importedTestRaces = imported.workouts.filter { it.week == week.number && it.type == WorkoutType.TEST_RACE }.map { it.title }
        val label = when {
            testRaces == importedTestRaces -> week.label
            testRaces.isEmpty() -> null
            else -> testRaces.joinToString(" · ")
        }
        val volume = inWeek.filter { it.type != WorkoutType.MORNING_RUN }.mapNotNull { it.distance }
            .fold(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP)
        return week.copy(label = label, volume = volume)
    }
}
