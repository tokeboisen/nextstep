package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRace
import java.nio.charset.StandardCharsets
import java.util.UUID

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * CMD-01 "Calculate workouts" i første version (resolved question 9): workouts bygges ikke fra bunden, men ud fra den
 * importerede training plan, som [imported] er. CMD-01 placerer testløbene og det primære mål efter reglerne og beregner
 * pace og HR ud fra atletens nuværende zoner ([WorkoutZones]).
 *
 * Placeringen bruger kun pastyper, som den importerede training plan har efter definitionsfilerne:
 *
 * - Et testløb bygges efter sin definitionsfil: One mile efter Training-MileTest.md (den importerede "Mile-test") og 5 km
 *   efter Training-5KTest.md (den importerede "5 km-test", som testløb). 10 km og Half marathon har ingen definitionsfil og
 *   placeres ikke ([unplaced]).
 * - Reglen "A test race takes the place of the quality workout of its week, and the day before it is easy or rest": ligger
 *   testløbet på en dag med et kvalitetspas (Speed, Threshold eller Tempo), tager det dets plads; ellers fjernes ugens
 *   første kvalitetspas. Dagen før beholder kun et rolig løb (Easy) eller et morgenløb; andet fjernes (hvile).
 * - Et testløb i den importerede training plan, som atleten ikke har planlagt, giver pladsen tilbage til det speed-pas, det
 *   erstattede (Training-MileTest.md: "erstatter ugens speed-pas"): speed-passet fra den nærmeste uge, der ikke er en
 *   deload-uge (den tidligste ved lige langt).
 * - Restitution efter testløbet (Training-Recovery.md, Dosering): først recovery-dagene, hvor dagen efter løbet er hvile
 *   (variant "Hvile: dagen efter test eller løb") og de følgende kun beholder et valgfrit morgenløb; derefter rolige løb i
 *   stedet for kvalitetspas, til første kvalitetspas tidligst må ligge. Det rolige løb er ugens første Easy-pas.
 * - Det primære mål er den importerede training plans løb, når målet er 5 km på løbets dato: så er løbet planens sidste
 *   workout, og planen slutter med recovery-perioden (Training-Recovery.md: "Efter målløbet slutter planen med
 *   recovery-perioden"). Andre mål kræver, at blokke og uger bygges fra bunden, så den importerede race-uge bliver.
 *
 * Har atleten intet primært mål ([testRaces] er null), bliver den importerede training plans testløb, som de er.
 */
class CalculateWorkouts(
    private val imported: TrainingPlan,
    private val zones: WorkoutZones,
) {

    /** Planlagte testløb, som ikke kunne placeres (ingen definitionsfil eller uden for training planen). */
    val unplaced = mutableListOf<TestRace>()

    private val size = imported.weeks.size * 7
    private val days: List<MutableList<Workout>> = List(size) { mutableListOf() }

    init {
        for (workout in imported.workouts) index(workout).takeIf { it in 0 until size }?.let { days[it] += workout }
    }

    /** CMD-01 for [testRaces] (Feature-006 AGG-02) og [primaryGoal] (Feature-006 AGG-01): alle workouts i training planen. */
    fun calculate(testRaces: List<TestRace>?, primaryGoal: PrimaryGoal?): List<Workout> {
        if (testRaces != null) placeTestRaces(testRaces)
        placePrimaryGoal(primaryGoal)
        return days.flatMapIndexed { index, workouts -> workouts.map { zones.recalculate(it.placedAt(index)) } }
    }

    private fun placeTestRaces(testRaces: List<TestRace>) {
        val planned = testRaces.mapNotNull { race ->
            val index = imported.dayIndex(race.date)
            if (index in 0 until size && template(race.distance) != null) {
                index.toInt() to race
            } else {
                unplaced += race
                null
            }
        }.sortedBy { it.first }
        // Importerede testløb, som atleten ikke har planlagt, giver pladsen tilbage til speed-passet.
        for (workout in imported.workouts.filter { it.type == WorkoutType.TEST_RACE }) {
            val index = index(workout)
            if (planned.none { (i, race) -> i == index && template(race.distance)?.title == workout.title }) {
                days[index].removeAll { it.id == workout.id }
                speedWorkout(workout.week)?.let { days[index] += it.copied(index) }
            }
        }
        for ((index, race) in planned) {
            val test = checkNotNull(template(race.distance))
            if (days[index].none { it.type == WorkoutType.TEST_RACE && it.title == test.title }) {
                val tookQualityPlace = days[index].any { it.type in QUALITY }
                days[index].clear()
                days[index] += test.copy(type = WorkoutType.TEST_RACE).copied(index)
                if (!tookQualityPlace) removeFirstQualityWorkoutOfWeek(index)
            }
            if (index > 0) days[index - 1].retainAll { it.type in EASY_OR_REST }
            Recovery.of(race.distance)?.let { recovery(index, it) }
        }
    }

    /** Det primære mål er den importerede training plans løb, når målet er 5 km på løbets dato; planen slutter med det. */
    private fun placePrimaryGoal(primaryGoal: PrimaryGoal?) {
        val race = imported.workouts.firstOrNull { it.type == WorkoutType.RACE && it.title == TrainingPlanImport.FIVE_KM_TEST } ?: return
        if (primaryGoal?.distance != GoalDistance.FIVE_KM || imported.dateOf(race.week, race.day) != primaryGoal.date) return
        for (index in index(race) + 1 until size) days[index].clear()
    }

    /**
     * Restitution efter et testløb på [index]: recovery-dagene (dagen efter er hvile, de næste beholder kun et valgfrit
     * morgenløb), og derefter rolige løb i stedet for kvalitetspas, til første kvalitetspas tidligst må ligge.
     */
    private fun recovery(index: Int, recovery: Recovery) {
        for (day in 1..recovery.recoveryDays) {
            val workouts = days.getOrNull(index + day) ?: return
            if (day == 1) workouts.clear() else workouts.retainAll { it.type == WorkoutType.MORNING_RUN }
        }
        for (day in recovery.recoveryDays + 1 until recovery.firstQualityDay) {
            val i = index + day
            val workouts = days.getOrNull(i) ?: return
            if (workouts.any { it.type in QUALITY }) {
                workouts.removeAll { it.type in QUALITY }
                easyWorkout(i / 7 + 1)?.let { workouts += it.copied(i) }
            }
        }
    }

    private fun removeFirstQualityWorkoutOfWeek(index: Int) {
        val monday = index - index % 7
        for (i in monday until monday + 7) {
            if (i == index) continue
            val quality = days[i].firstOrNull { it.type in QUALITY } ?: continue
            days[i].remove(quality)
            return
        }
    }

    /** Testløbets workout efter sin definitionsfil, som den importerede training plan har den. */
    private fun template(distance: GoalDistance): Workout? = when (distance) {
        GoalDistance.ONE_MILE -> imported.workouts.firstOrNull { it.type == WorkoutType.TEST_RACE && it.title == TrainingPlanImport.MILE_TEST }
        GoalDistance.FIVE_KM -> imported.workouts.firstOrNull { it.title == TrainingPlanImport.FIVE_KM_TEST }
        else -> null
    }

    /** Speed-passet i uge [week] eller i den nærmeste uge, der ikke er en deload-uge (den tidligste ved lige langt). */
    private fun speedWorkout(week: Int): Workout? = nearestWorkout(week, WorkoutType.SPEED) { it.number == week || !it.deload }

    /** Ugens første Easy-pas, eller det første i den nærmeste uge, der har et (den tidligste ved lige langt). */
    private fun easyWorkout(week: Int): Workout? = nearestWorkout(week, WorkoutType.EASY) { true }

    /** Den første workout af typen [type] i uge [week] eller i den nærmeste uge, [accept] tager imod. */
    private fun nearestWorkout(week: Int, type: WorkoutType, accept: (Week) -> Boolean): Workout? =
        (0..imported.weeks.size).asSequence()
            .flatMap { distance -> sequenceOf(week - distance, week + distance).distinct() }
            .mapNotNull { number -> imported.weeks.firstOrNull { it.number == number }?.takeIf(accept) }
            .firstNotNullOfOrNull { w -> imported.workouts.filter { it.week == w.number && it.type == type }.minByOrNull { it.day } }

    private fun index(workout: Workout): Int = (workout.week - 1) * 7 + workout.day

    /** Workouten flyttet til dagen [index] (uændret, hvis den allerede ligger der). */
    private fun Workout.placedAt(index: Int): Workout = copy(week = index / 7 + 1, day = index % 7)

    /**
     * En kopi af en importeret workout på dagen [index] med et fast ID ud fra training planen, dagen, typen og titlen, så
     * den får samme ID, hver gang SVC-01 placerer den samme workout på samme dag.
     */
    private fun Workout.copied(index: Int): Workout {
        val week = index / 7 + 1
        val day = index % 7
        val id = UUID.nameUUIDFromBytes("${imported.id}/$week/$day/$type/$title".toByteArray(StandardCharsets.UTF_8)).toString()
        return copy(id = id, week = week, day = day)
    }

    /** Recovery-dage lige efter løbet og den dag efter løbet, hvor første kvalitetspas tidligst må ligge (Training-Recovery.md). */
    data class Recovery(val recoveryDays: Int, val firstQualityDay: Int) {
        companion object {
            /**
             * Tabellen i Training-Recovery.md, Dosering, for testløbenes distancer. "Manuel distance" bruges kun efter
             * målløbet, som slutter planen, og "Run longer" er ikke et løb; de giver null.
             */
            fun of(distance: GoalDistance): Recovery? = when (distance) {
                GoalDistance.ONE_MILE -> Recovery(1, 3)
                GoalDistance.FIVE_KM -> Recovery(2, 4)
                GoalDistance.TEN_KM -> Recovery(3, 5)
                GoalDistance.HALF_MARATHON -> Recovery(5, 8)
                GoalDistance.DISTANCE_IN_KM, GoalDistance.RUN_LONGER -> null
            }
        }
    }

    private companion object {
        /** Kvalitetspas: Speed, Threshold og Tempo (Training-paradigme.md: højst to pr. uge, aldrig dage i træk). */
        val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO)

        /** "Easy or rest": et rolig løb eller en recovery-dag (hvile eller et valgfrit morgenløb, Training-Recovery.md). */
        val EASY_OR_REST = setOf(WorkoutType.EASY, WorkoutType.MORNING_RUN)
    }
}
