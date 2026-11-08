package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * Feature-003 CMD-01 "Calculate workouts", reglen "Pace and HR come from the athlete's current zones (Feature-002) … Every
 * step has a zone, a pace and an HR from the athlete's current zones" (AGG-02): hvordan den importerede training plans trin
 * placeres i zonerne fra LT HR 169 og LT pace 4:29 (Athlete-zones.md), og hvordan pace og HR beregnes fra nye zoner.
 */
class WorkoutZonesTest : IntegrationTest() {

    @Autowired
    private lateinit var trainingPlanImport: TrainingPlanImport

    private val zones = WorkoutZones()

    @Test
    fun `The steps of the imported plan are placed in the zone of their pace, otherwise of their HR - CMD-01, AGG-02 Steps › Zone`() {
        val placed = mapOf(
            ("6:15–6:45" to "<130") to ZoneName.RECOVERY,
            ("6:30–7:00" to "<130") to ZoneName.RECOVERY,
            ("6:30–7:00" to "Styres ikke på 30″") to ZoneName.RECOVERY,
            ("Gang/let jog" to "<130") to ZoneName.RECOVERY,
            ("Gang/stå" to "<130") to ZoneName.RECOVERY,
            ("5:45–6:00" to "<140") to ZoneName.EASY_LONG,
            ("5:30–5:50" to "135–145") to ZoneName.EASY_LONG,
            // 6:00 er midt mellem easy/long (til 5:59) og restitution (fra 6:14), så pulsen afgør det.
            ("5:45–6:15" to "130–145") to ZoneName.EASY_LONG,
            ("4:34–4:39" to "159–164") to ZoneName.SUB_THRESHOLD,
            ("4:34–4:39" to "159–168 (Z4, under 169)") to ZoneName.SUB_THRESHOLD,
            ("4:39" to "159–164 (Z4, under 169)") to ZoneName.SUB_THRESHOLD,
            // Rolig tempo (LT pace +10–15″) har ingen pacezone; pulsen er sub-threshold.
            ("4:39–4:44" to "159–164 (Z4, under 169)") to ZoneName.SUB_THRESHOLD,
            ("4:24–4:34" to "162–169") to ZoneName.THRESHOLD,
            ("4:14–4:19" to "Når ikke LT-puls på 2′") to ZoneName.SHORT_THRESHOLD_PIECES,
            ("4:15" to "Styres ikke – over 169 i anden halvdel") to ZoneName.SHORT_THRESHOLD_PIECES,
            ("<4:14 – næsten maks" to "Over LT-puls (>169)") to ZoneName.OVER_LT2,
            ("3:55–4:05" to "Styres ikke – stiger mod max (189)") to ZoneName.OVER_LT2,
            ("Hurtigt og afslappet (~3:45–4:00)" to "Styres ikke – stiger kort") to ZoneName.OVER_LT2,
        )

        for ((step, zone) in placed) assertEquals(zone, zones.zoneOf(step.first, step.second), "$step")
    }

    // Tolkningen af de importerede trin: kun 20″ i 10-20-30 og 10-20-30-workouternes egen pace og HR har ingen zone.
    @Test
    fun `Only the 20 seconds of 10-20-30 cannot be placed in a zone - their pace and HR stay as they are`() {
        val plan = trainingPlanImport.seedTrainingPlan()
        val steps = plan.workouts.flatMap { workout -> workout.steps.flatMap { it.steps ?: listOf(it) } }

        assertEquals(setOf("4:50–5:15" to "Styres ikke på 20″"), steps.filter { zones.zoneOf(it.pace, it.hr) == null }.map { it.pace to it.hr }.toSet())
        assertEquals(setOf("4:50–5:15" to "Op mod 169"), plan.workouts.filter { zones.zoneOf(it.pace, it.hr) == null }.map { it.pace to it.hr }.toSet())

        val recalculated = WorkoutZones(current = ZoneValues.of(172, 265, 189)).recalculate(plan.workouts.first { it.type == WorkoutType.SPEED })
        val twenty = recalculated.steps.flatMap { it.steps.orEmpty() }.first { it.pace == "4:50–5:15" }
        assertEquals(null, twenty.zone)
        assertEquals("Styres ikke på 20″", twenty.hr)
        assertEquals("4:50–5:15" to "Op mod 169", recalculated.pace to recalculated.hr)
    }

    // Med de zoner, planen er lavet efter, ændres intet ud over trinenes zone.
    @Test
    fun `With the zones the plan was made from, only the zone of each step is added - CMD-01`() {
        val plan = trainingPlanImport.seedTrainingPlan()

        for (workout in plan.workouts) {
            val recalculated = zones.recalculate(workout)
            assertEquals(workout.copy(steps = recalculated.steps.map(::withoutZone)), recalculated.copy(steps = recalculated.steps.map(::withoutZone)))
        }
        val threshold = zones.recalculate(plan.workouts.first { it.type == WorkoutType.THRESHOLD })
        assertEquals(listOf("EASY_LONG", "SHORT_THRESHOLD_PIECES", "RECOVERY", "SUB_THRESHOLD"), threshold.steps.take(4).map { it.zone })
    }

    // Feature-002: zonerne er procenter af LT HR, og pacezonerne er LT pace plus en fast forskel.
    @Test
    fun `Pace and HR come from the new zones with the same place in the zone - LT HR 172 and LT pace 4-25`() {
        val newZones = WorkoutZones(current = ZoneValues.of(172, 265, 189))
        fun step(pace: String, hr: String) = Step(1, StepKind.RUN, "10:00", garminTarget = GarminTarget.PACE, pace = pace, hr = hr)
        fun recalculate(pace: String, hr: String) = newZones.recalculate(workout(listOf(step(pace, hr)))).steps.single().let { it.pace to it.hr }

        // Threshold 162–169 → 165–172 og sub-threshold 159–164 → 162–167 som zonerne i Feature-002; pace 4 sekunder hurtigere.
        assertEquals("4:20–4:30" to "165–172", recalculate("4:24–4:34", "162–169"))
        assertEquals("4:30–4:35" to "162–171 (Z4, under 172)", recalculate("4:34–4:39", "159–168 (Z4, under 169)"))
        assertEquals("4:35" to "162–167 (Z4, under 172)", recalculate("4:39", "159–164 (Z4, under 169)"))
        // Restitution under easy/long-zonens nedre grænse (132); "<140" beholder sin procent af LT HR (140 × 172 / 169 = 142,5).
        assertEquals("6:11–6:41" to "<132", recalculate("6:15–6:45", "<130"))
        assertEquals("5:41–5:56" to "<142", recalculate("5:45–6:00", "<140"))
        assertEquals("5:41–6:11" to "132–148", recalculate("5:45–6:15", "130–145"))
        // Tekst og varigheder i teksten bliver; max HR er max HR.
        assertEquals("Gang/let jog" to "<132", recalculate("Gang/let jog", "<130"))
        assertEquals("6:26–6:56" to "Styres ikke på 30″", recalculate("6:30–7:00", "Styres ikke på 30″"))
        assertEquals("<4:10 – næsten maks" to "Over LT-puls (>172)", recalculate("<4:14 – næsten maks", "Over LT-puls (>169)"))
        assertEquals("3:51–4:01" to "Styres ikke – stiger mod max (189)", recalculate("3:55–4:05", "Styres ikke – stiger mod max (189)"))
    }

    // Summary, noter, splits, target time og Garmin note gentager pace, HR og den forventede tid og følger med.
    @Test
    fun `The summary, notes, splits and target time follow the new pace - the mile test and the 5 km test at LT pace 4-25`() {
        val plan = trainingPlanImport.seedTrainingPlan()
        val newZones = WorkoutZones(current = ZoneValues.of(169, 265, 189))

        val mile = newZones.recalculate(plan.workouts.first { it.title == TrainingPlanImport.MILE_TEST })
        assertEquals("3:51–4:01", mile.pace)
        assertEquals("OP + 4×20″ strides + 1609 m maksimalt (~6:19, @3:51–4:01), puls styres ikke + NL", mile.summary)
        assertEquals("Splits ved ~6:19", mile.splits?.label)
        assertEquals(listOf("1:34", "3:09", "4:43", "6:19"), mile.splits?.rows?.map { it.time })
        assertEquals("Maksimalt og jævnt – første 400 m ikke hurtigere end 1:34", mile.steps[2].note)
        assertEquals("Hurtigt og afslappet (~3:41–3:56)", mile.steps[1].steps?.first()?.pace)

        val race = newZones.recalculate(plan.workouts.first { it.title == TrainingPlanImport.FIVE_KM_TEST })
        assertEquals("4:11", race.pace)
        assertEquals("~20:55", race.targetTime)
        assertEquals("OP + 4×20″ strides + 5 km @4:11 (~20:55), puls styres ikke + NL", race.summary)
        assertEquals(listOf("4:11", "8:22", "12:33", "20:55"), race.splits?.rows?.map { it.time })
        assertEquals("Første km ikke hurtigere end 4:11; fra 3 km må tempoet øges", race.steps[2].note)
        // Control rules ændres ikke.
        assertEquals(plan.workouts.first { it.title == TrainingPlanImport.FIVE_KM_TEST }.controlRules, race.controlRules)
    }

    private fun withoutZone(step: Step): Step = step.copy(zone = null, steps = step.steps?.map(::withoutZone))

    private fun workout(steps: List<Step>) = Workout(
        id = "w", week = 1, day = 1, type = WorkoutType.THRESHOLD, title = "Test", purpose = "Test", summary = "Test",
        pace = "Tekst", hr = "Tekst", steps = steps,
    )
}
