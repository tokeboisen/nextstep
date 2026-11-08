package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-001, reglen om den foruddefinerede atlet: "The current training plan 5k-2026 is imported as the first
 * training plan". Importen gemmer Feature-003 EVT-02 "Training plan updated" med AGG-03 og AGG-02 for den foruddefinerede
 * atlet. Feature-003 SVC-01 kan have genberegnet 5k-2026 under testkørslen, så testene læser den importerede udgave: streamens
 * første EVT-02.
 */
class TrainingPlanImportTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var trainingPlanImport: TrainingPlanImport

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Test
    fun `The current program 5k-2026 is imported as the first training plan - Feature-003 EVT-02 Training plan updated`() {
        val first = checkNotNull(eventStore.firstEvent("training-plan:5k-2026"))
        assertEquals(TrainingPlanUpdated.TYPE, first.type)
        assertEquals(Athletes.PREDEFINED.username, jsonMapper.readValue(first.data, TrainingPlanUpdated::class.java).athlete)

        val plan = checkNotNull(trainingPlans.imported("5k-2026"))
        assertEquals(LocalDate.of(2026, 11, 2), plan.start)
        assertEquals(LocalDate.of(2027, 1, 24), plan.end())
        assertEquals(12, plan.weeks.size)
        assertEquals(listOf(1 to "Genopbygning", 2 to "Opbygning", 3 to "Skarpning mod 5 km"), plan.blocks.map { it.number to it.name })
        assertEquals(Week(4, 1, BigDecimal(30), deload = true, race = false, label = "Deload"), plan.weeks[3])
        assertEquals("Næste skridt", plan.closingMessage?.title)

        val race = checkNotNull(plan.workoutOn(12, 5))
        assertEquals(WorkoutType.RACE, race.type)
        assertEquals(null, race.totalTime)
        assertEquals("~21:15", race.targetTime)

        // Mile-testen: opvarmning, 4 × strides (2 trin), 1609 m og nedløb – Garmin-trin nummereret som i Garmin.
        val mileTest = checkNotNull(plan.workoutOn(1, 1))
        assertEquals(WorkoutType.TEST_RACE, mileTest.type)
        assertEquals(listOf(1, 2, 3, 4), mileTest.steps.map { it.number })
        assertEquals(4, mileTest.steps[1].repeat)
        assertEquals(listOf(StepKind.RUN, StepKind.RECOVERY), mileTest.steps[1].steps?.map { it.kind })
        assertEquals(GarminTarget.HR, mileTest.steps[0].garminTarget)
        assertEquals(5, mileTest.garminSteps())
    }

    // Feature-003: "Each workout has its own ID … a recalculation keeps the completions."
    @Test
    fun `Every imported workout has its own ID - Feature-003 AGG-02 Workout`() {
        val plan = checkNotNull(trainingPlans.imported("5k-2026"))
        val ids = plan.workouts.map { it.id }

        assertEquals(78, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.none { it.isBlank() })
        // ID'erne står i eventet, så de er de samme, hver gang training planen læses.
        assertEquals(ids, checkNotNull(trainingPlans.imported("5k-2026")).workouts.map { it.id })
    }

    @Test
    fun `The seed is not imported again when a training plan exists`() {
        val before = eventStore.readStream("training-plan:5k-2026").size

        assertFalse(trainingPlanImport.importIfNoTrainingPlan())

        assertEquals(before, eventStore.readStream("training-plan:5k-2026").size)
    }
}
