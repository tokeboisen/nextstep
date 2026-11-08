package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount.ManageGarminConnectAccountService
import dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount.SetGarminConnectApiKey
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.garminconnect.FakeGarminConnect
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlanImport
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-004 "Complete workout": US-01 (CMD-01 → EVT-02), US-02 (CMD-03 → EXT-01 → AGG-03 → EVT-04), US-03 (CMD-02 →
 * EVT-03) og US-04 (CMD-04 → EVT-05). Kommandoerne adresserer workoutens ID (B1, B2). Hver test har sin egen training
 * plan, så testene ikke deler streams i databasen.
 *
 * Garmin Connect (EXT-01) er den falske Garmin ([FakeGarminConnect]). Hver test forbinder atleten med sin egen nøgle
 * (Feature-008), så Garmin-kontoen kun har testens aktiviteter, og hver aktivitet har sit eget Garmin activity ID.
 */
class CompleteWorkoutTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var trainingPlanImport: TrainingPlanImport

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var completeWorkoutService: CompleteWorkoutService

    @Autowired
    private lateinit var garminActivityList: GarminActivityList

    @Autowired
    private lateinit var manageGarminConnectAccount: ManageGarminConnectAccountService

    /** Det importerede program under et nyt ID: workouts har samme indhold, men egne ID'er. */
    private fun recordFiveK(): TrainingPlan =
        trainingPlanImport.seedTrainingPlan().copy(id = TestTrainingPlans.uniqueId("5k-2026")).also { trainingPlans.record(it) }

    // US-01, Scenario: The athlete marks today's workout as completed
    @Test
    fun `The athlete marks today's workout as completed - CMD-01 records EVT-02`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))

        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        assertEquals(
            listOf(event(WorkoutCompleted.TYPE, """{"trainingPlan":"${plan.id}","workout":"${workout.id}","week":2,"day":1}""")),
            recordedEvents(workout),
        )
        // The button shows "✓ Completed" (VIEW-03), og i filteret Week tæller "x/y" workouten med.
        trainingPlanView(plan, LocalDate.of(2026, 11, 10)).andExpect {
            status { isOk() }
            jsonPath("$.weeks[1].days[1].workout.completed") { value(true) }
            jsonPath("$.weeks[1].completed") { value(1) }
            jsonPath("$.weeks[1].workouts") { value(7) }
        }
    }

    // US-01, Scenario: Completion is stored per training plan
    @Test
    fun `Completion is stored per training plan - CMD-01 records EVT-02 only for its training plan`() {
        val fiveK = recordFiveK()
        val mile = TestTrainingPlans.plan(
            TestTrainingPlans.uniqueId("mile-2026"),
            LocalDate.of(2026, 11, 2),
            weeks = 1,
            workouts = listOf(TestTrainingPlans.workout(week = 1, day = 1)),
        ).also { trainingPlans.record(it) }
        val fiveKWorkout = checkNotNull(fiveK.workoutOn(week = 1, day = 1))

        markWorkoutCompleted(fiveK, fiveKWorkout).andExpect { status { isNoContent() } }

        assertEquals(listOf(WorkoutCompleted.TYPE), recordedEvents(fiveKWorkout).map { it.first })
        assertEquals(fiveK.id, recordedEvents(fiveKWorkout).single().second["trainingPlan"].asString())
        assertEquals(emptyList(), recordedEvents(checkNotNull(mile.workoutOn(week = 1, day = 1))))
        trainingPlanView(mile).andExpect {
            status { isOk() }
            jsonPath("$.weeks[0].days[1].workout.completed") { value(false) }
        }
    }

    // US-02, Scenario: The athlete completes a workout with a Garmin activity
    @Test
    fun `The athlete completes a workout with a Garmin activity - CMD-03 records EVT-04`() {
        // Given the training plan has a workout on Tuesday in week 2
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        // And Garmin Connect has a run from Tuesday at 17:30 that has not been chosen
        val run = FakeGarminConnect.Activity(
            start = TUESDAY_WEEK_2.atTime(17, 30),
            workoutName = "Threshold 4 × 8′",
            splits = listOf(FakeGarminConnect.Split("INTERVAL_ACTIVE", 4, 6400.0, 1920.0, 6400.0 / 1920, 166.0, 172.0)),
        )
        connectGarmin().activities += run

        // When the athlete performs CMD-03 "Complete with Garmin activity" with Week 2, Day 1 and the run
        completeWithGarminActivity(plan, workout, run.id).andExpect { status { isNoContent() } }

        // Then EVT-04 "Workout completed with Garmin activity" is recorded with AGG-03 "Completed activity"
        val event = recordedEvents(workout).single()
        assertEquals(WorkoutCompletedWithGarminActivity.TYPE, event.first)
        assertEquals(plan.id, event.second["trainingPlan"].asString())
        assertEquals(workout.id, event.second["workout"].asString())
        val activity = event.second["completedActivity"]
        assertEquals(run.id, activity["garminActivityId"].asLong())
        assertEquals("Aarhus Løb", activity["name"].asString())
        assertEquals("Running", activity["activityType"].asString())
        assertEquals(TUESDAY_WEEK_2.atTime(17, 30), LocalDateTime.parse(activity["start"].asString()))
        assertEquals("Threshold 4 × 8′", activity["workoutName"].asString())
        assertEquals(8.0, activity["distance"].asDouble())
        assertEquals(2700, activity["duration"].asInt())
        assertEquals(339, activity["averagePace"].asInt())
        assertEquals(148, activity["averageHr"].asInt())
        assertEquals(7, activity["effort"].asInt())
        assertEquals("RUN", activity["intervals"][0]["kind"].asString())
        assertEquals(4, activity["intervals"][0]["count"].asInt())
        // And the button shows "✓ Completed" (VIEW-03), and VIEW-04 "Completed activity" has the activity from Garmin
        trainingPlanView(plan, TUESDAY_WEEK_2).andExpect {
            status { isOk() }
            jsonPath("$.weeks[1].days[1].workout.completed") { value(true) }
            jsonPath("$.weeks[1].days[1].workout.garminActivity.garminActivityId") { value(run.id) }
            jsonPath("$.weeks[1].days[1].workout.garminActivity.maxHr") { value(171) }
            jsonPath("$.weeks[1].days[1].workout.completedActivity") { value(null) }
            jsonPath("$.weeks[1].completed") { value(1) }
        }
    }

    // US-02, Scenario: The Garmin list only shows runs that have not been chosen
    @Test
    fun `The Garmin list only shows runs that have not been chosen - EXT-01 shows the run from yesterday and then the treadmill run`() {
        val athlete = testAthlete()
        val account = connectGarmin(athlete)
        // Given Garmin Connect has a run yesterday, a treadmill run 3 days ago, a bike ride today and a run 8 days ago
        val yesterday = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(1).atTime(17, 30))
        val treadmill = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(3).atTime(6, 15), typeKey = "treadmill_running", name = "Treadmill")
        val ride = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(7, 0), typeKey = "cycling", name = "Ride")
        val eightDaysAgo = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(8).atTime(17, 0))
        val twoDaysAgo = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(2).atTime(17, 0))
        account.activities += listOf(yesterday, treadmill, ride, eightDaysAgo, twoDaysAgo)
        // And a run from 2 days ago has already been chosen for another workout
        val plan = recordFiveK()
        completeWorkoutService.completeWithGarminActivity(athlete, plan.id, checkNotNull(plan.workoutOn(2, 0)).id, twoDaysAgo.id, TUESDAY_WEEK_2)

        // When the athlete completes a workout in VIEW-01 "Training plan"
        val list = garminActivityList.view(athlete, TUESDAY_WEEK_2)

        // Then the list shows the run from yesterday and then the treadmill run
        assertEquals(GarminListStatus.ACTIVITIES, list.status)
        assertEquals(listOf(yesterday.id, treadmill.id), list.activities.map { it.garminActivityId })
        assertEquals(
            GarminActivityRow(treadmill.id, TUESDAY_WEEK_2.minusDays(3).atTime(6, 15), "Treadmill", "Treadmill running", java.math.BigDecimal("8.00"), 2700, 339),
            list.activities[1],
        )
        assertEquals(LocalDate.of(2026, 11, 4), list.from)
    }

    // US-02, Scenario: A chosen Garmin activity cannot be chosen again (the run 123 in the scenario)
    @Test
    fun `A chosen Garmin activity cannot be chosen again - CMD-03 records no Event`() {
        val plan = recordFiveK()
        val tuesday = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val thursday = checkNotNull(plan.workoutOn(week = 2, day = 3))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        connectGarmin().activities += run
        // Given the run has been chosen for week 2, day 1
        completeWithGarminActivity(plan, tuesday, run.id).andExpect { status { isNoContent() } }

        // When the athlete performs CMD-03 "Complete with Garmin activity" with Week 2, Day 3 and the run
        completeWithGarminActivity(plan, thursday, run.id, TUESDAY_WEEK_2.plusDays(2)).andExpect {
            status { isConflict() }
            jsonPath("$.detail") { value("The Garmin activity has already been chosen for a workout.") }
        }

        // Then no Event is recorded
        assertEquals(emptyList(), recordedEvents(thursday))
        assertEquals(listOf(WorkoutCompletedWithGarminActivity.TYPE), recordedEvents(tuesday).map { it.first })
    }

    // US-03, Scenario: The athlete undoes a completion
    @Test
    fun `The athlete undoes a completion - CMD-02 records EVT-03 after EVT-02`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val completed = WorkoutCompleted(plan.id, workout.id, 2, 1)
        eventStore.append(WorkoutCompletion.streamId(workout.id), 0, listOf(NewEvent(WorkoutCompleted.TYPE, completed)))

        undoWorkoutCompletion(plan, workout).andExpect { status { isNoContent() } }

        val data = """{"trainingPlan":"${plan.id}","workout":"${workout.id}","week":2,"day":1}"""
        assertEquals(
            listOf(event(WorkoutCompleted.TYPE, data), event(WorkoutCompletionUndone.TYPE, data)),
            recordedEvents(workout),
        )
        // The button shows "Mark as completed"
        trainingPlanView(plan).andExpect {
            status { isOk() }
            jsonPath("$.weeks[1].days[1].workout.completed") { value(false) }
        }
    }

    // US-03, Scenario: Undo makes the Garmin activity available again (the run 123 in the scenario)
    @Test
    fun `Undo makes the Garmin activity available again - CMD-02 records EVT-03 after EVT-04`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        connectGarmin().activities += run
        // Given EVT-04 "Workout completed with Garmin activity" has been recorded for week 2, day 1 with the run
        completeWithGarminActivity(plan, workout, run.id).andExpect { status { isNoContent() } }
        garminActivities(TUESDAY_WEEK_2).andExpect {
            jsonPath("$.status") { value("ACTIVITIES") }
            jsonPath("$.activities.length()") { value(0) }
        }

        // When the athlete performs CMD-02 "Undo workout completion" with Week 2 and Day 1
        undoWorkoutCompletion(plan, workout).andExpect { status { isNoContent() } }

        // Then EVT-03 "Workout completion undone" is recorded
        assertEquals(listOf(WorkoutCompletedWithGarminActivity.TYPE, WorkoutCompletionUndone.TYPE), recordedEvents(workout).map { it.first })
        // And the run is shown in the Garmin list again
        garminActivities(TUESDAY_WEEK_2).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("ACTIVITIES") }
            jsonPath("$.activities[0].garminActivityId") { value(run.id) }
            jsonPath("$.activities[0].name") { value("Aarhus Løb") }
            jsonPath("$.activities[0].averagePace") { value(339) }
        }
        trainingPlanView(plan, TUESDAY_WEEK_2).andExpect {
            jsonPath("$.weeks[1].days[1].workout.completed") { value(false) }
            jsonPath("$.weeks[1].days[1].workout.garminActivity") { value(null) }
        }
    }

    // Regel (CMD-03, EXT-01): "If Garmin Connect is not connected … the Garmin list shows 'Connect Garmin again', and the
    // athlete can still complete the workout by hand (CMD-01)."
    @Test
    fun `Connect Garmin again when Garmin Connect is not connected - CMD-03 is rejected, and CMD-01 still completes the workout`() {
        val athlete = testAthlete()
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))

        assertEquals(GarminListStatus.CONNECT_GARMIN_AGAIN, garminActivityList.view(athlete, TUESDAY_WEEK_2).status)
        assertFailsWith<ConnectGarminAgainException> {
            completeWorkoutService.completeWithGarminActivity(athlete, plan.id, workout.id, FakeGarminConnect.activityId(), TUESDAY_WEEK_2)
        }
        assertEquals(emptyList(), recordedEvents(workout))

        completeWorkoutService.markWorkoutCompleted(plan.id, workout.id)
        assertEquals(listOf(WorkoutCompleted.TYPE), recordedEvents(workout).map { it.first })
    }

    // Regel (CMD-03, EXT-01): "… or Garmin rejects the key, the Garmin list shows 'Connect Garmin again'" (Feature-008: f.eks.
    // fordi nøglen er udløbet eller slettet).
    @Test
    fun `Connect Garmin again when Garmin rejects the key later - the list and CMD-03 say so, and no Event`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        val account = connectGarmin()
        account.activities += run

        account.rejected = true

        garminActivities(TUESDAY_WEEK_2).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("CONNECT_GARMIN_AGAIN") }
        }
        completeWithGarminActivity(plan, workout, run.id).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("CONNECT_GARMIN_AGAIN") }
            jsonPath("$.detail") { value("Connect Garmin again. You can still complete the workout without a Garmin activity.") }
        }
        assertEquals(emptyList(), recordedEvents(workout))
    }

    // Regel (Feature-008 CMD-02, AGG-03): atleten taster nøglens udløbsdato; efter den bruges nøglen ikke.
    @Test
    fun `Connect Garmin again when the key has expired - the expired key is not used`() {
        val athlete = testAthlete()
        val account = connectGarmin(athlete, expiry = "2026-11-09", today = LocalDate.of(2026, 11, 5))
        account.activities += FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(1).atTime(17, 30))

        assertEquals(GarminListStatus.ACTIVITIES, garminActivityList.view(athlete, LocalDate.of(2026, 11, 9)).status)
        assertEquals(GarminListStatus.CONNECT_GARMIN_AGAIN, garminActivityList.view(athlete, TUESDAY_WEEK_2).status)
    }

    @Test
    fun `Garmin Connect cannot be reached - the list says so, and CMD-03 answers 503 with no Event`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        val account = connectGarmin()
        account.activities += run

        account.unavailable = true

        garminActivities(TUESDAY_WEEK_2).andExpect { jsonPath("$.status") { value("UNAVAILABLE") } }
        completeWithGarminActivity(plan, workout, run.id).andExpect { status { isServiceUnavailable() } }
        assertEquals(emptyList(), recordedEvents(workout))
    }

    // Regel (VIEW-01, CMD-03): Garmin-listen har kun løb fra de seneste 7 dage, og CMD-03 tager kun dem.
    @Test
    fun `CMD-03 only takes a run from the last 7 days that Garmin knows - 400 and no Event`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val ride = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(7, 0), typeKey = "cycling")
        val old = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.minusDays(7).atTime(17, 0))
        connectGarmin().activities += listOf(ride, old)

        for (id in listOf(ride.id, old.id, FakeGarminConnect.activityId())) {
            completeWithGarminActivity(plan, workout, id).andExpect { status { isBadRequest() } }
        }
        mockMvc.post(command(plan, workout, "complete-with-garmin-activity") + "?date=$TUESDAY_WEEK_2") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isBadRequest() } }

        assertEquals(emptyList(), recordedEvents(workout))
    }

    // VIEW-05 er kun fødet af EVT-02: efter EVT-04 er Garmin-aktiviteten workoutens Completed activity, så CMD-04 afvises.
    @Test
    fun `CMD-04 is rejected after EVT-04 - the Garmin activity is the Completed activity`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        connectGarmin().activities += run
        completeWithGarminActivity(plan, workout, run.id).andExpect { status { isNoContent() } }

        setCompletedActivityDetails(plan, workout, """{"duration":2730,"distance":7.25}""").andExpect { status { isConflict() } }

        assertEquals(listOf(WorkoutCompletedWithGarminActivity.TYPE), recordedEvents(workout).map { it.first })
    }

    // Knappen tilbyder kun CMD-03, når workouten ikke er completed; en CMD-03 til en completed workout gemmer intet.
    @Test
    fun `CMD-03 is rejected when the workout is already completed - no EVT-04`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 1))
        val run = FakeGarminConnect.Activity(start = TUESDAY_WEEK_2.atTime(17, 30))
        connectGarmin().activities += run
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        completeWithGarminActivity(plan, workout, run.id).andExpect { status { isConflict() } }

        assertEquals(listOf(WorkoutCompleted.TYPE), recordedEvents(workout).map { it.first })
    }

    // Regel (AGG-01, AGG-02): completion hører til workoutens ID, så den overlever en genberegning.
    @Test
    fun `Completion belongs to the workout ID and survives a recalculation - EVT-02 kept after Feature-003 EVT-02`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 3, day = 3))
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        // Genberegning: samme workout-ID'er, nye paces (Feature-003 EVT-02 "Training plan updated" igen).
        trainingPlans.record(plan.copy(workouts = plan.workouts.map { it.copy(pace = "4:30") }))

        trainingPlanView(plan).andExpect {
            status { isOk() }
            jsonPath("$.weeks[2].days[3].workout.pace") { value("4:30") }
            jsonPath("$.weeks[2].days[3].workout.completed") { value(true) }
        }
    }

    // Regel (AGG-04, CMD-01, CMD-04): VIEW-05 lader atleten taste Duration og Distance, og CMD-04 gemmer dem (EVT-05).
    @Test
    fun `The athlete sets the completed activity details - CMD-04 records EVT-05 after EVT-02`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 2))
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        setCompletedActivityDetails(plan, workout, """{"duration":2730,"distance":7.25}""").andExpect { status { isNoContent() } }

        assertEquals(
            listOf(
                event(WorkoutCompleted.TYPE, """{"trainingPlan":"${plan.id}","workout":"${workout.id}","week":2,"day":2}"""),
                event(
                    WorkoutCompletedManually.TYPE,
                    """{"trainingPlan":"${plan.id}","workout":"${workout.id}","duration":2730,"distance":7.25}""",
                ),
            ),
            recordedEvents(workout),
        )
        // VIEW-06 "Manually completed activity" viser Completed activity.
        trainingPlanView(plan).andExpect {
            jsonPath("$.weeks[1].days[2].workout.completed") { value(true) }
            jsonPath("$.weeks[1].days[2].workout.completedActivity.duration") { value(2730) }
            jsonPath("$.weeks[1].days[2].workout.completedActivity.distance") { value(7.25) }
        }
    }

    // Regel (CMD-02, AGG-03): "Undoing a completion also removes its Completed activity".
    @Test
    fun `Undoing a completion also removes its Completed activity - CMD-02 records EVT-03 after EVT-05`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 2))
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }
        setCompletedActivityDetails(plan, workout, """{"duration":1800,"distance":5}""").andExpect { status { isNoContent() } }

        undoWorkoutCompletion(plan, workout).andExpect { status { isNoContent() } }

        assertEquals(
            listOf(WorkoutCompleted.TYPE, WorkoutCompletedManually.TYPE, WorkoutCompletionUndone.TYPE),
            recordedEvents(workout).map { it.first },
        )
        trainingPlanView(plan).andExpect {
            jsonPath("$.weeks[1].days[2].workout.completed") { value(false) }
            jsonPath("$.weeks[1].days[2].workout.completedActivity") { value(null) }
        }
        // Efter en ny CMD-01 er der ingen Completed activity, før CMD-04 gemmer en ny.
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }
        trainingPlanView(plan).andExpect {
            jsonPath("$.weeks[1].days[2].workout.completed") { value(true) }
            jsonPath("$.weeks[1].days[2].workout.completedActivity") { value(null) }
        }
    }

    // VIEW-05 er fødet af EVT-02: CMD-04 kan kun udføres for en workout, der er completed med CMD-01.
    @Test
    fun `CMD-04 is rejected when the workout is not completed - no EVT-05`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 3))

        setCompletedActivityDetails(plan, workout, """{"duration":2730,"distance":7.25}""").andExpect { status { isConflict() } }

        assertEquals(emptyList(), recordedEvents(workout))
    }

    @Test
    fun `CMD-04 is rejected when the Completed activity is already set - only one EVT-05`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 3))
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }
        setCompletedActivityDetails(plan, workout, """{"duration":2730,"distance":7.25}""").andExpect { status { isNoContent() } }

        setCompletedActivityDetails(plan, workout, """{"duration":60,"distance":1}""").andExpect { status { isConflict() } }

        assertEquals(listOf(WorkoutCompleted.TYPE, WorkoutCompletedManually.TYPE), recordedEvents(workout).map { it.first })
    }

    @Test
    fun `CMD-04 needs a Duration and a Distance above zero - no EVT-05`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 3))
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        for (body in listOf("""{"distance":7.25}""", """{"duration":2730}""", """{"duration":0,"distance":7.25}""", """{"duration":2730,"distance":-1}""")) {
            setCompletedActivityDetails(plan, workout, body).andExpect { status { isBadRequest() } }
        }

        assertEquals(listOf(WorkoutCompleted.TYPE), recordedEvents(workout).map { it.first })
    }

    // Knappen skifter tilstand; en CMD-01 til en workout, der allerede er completed (f.eks. fra en anden enhed),
    // gemmer intet nyt Event, og det samme gælder CMD-02 til en workout, der ikke er completed.
    @Test
    fun `CMD-01 and CMD-02 record nothing when the workout already has that state`() {
        val plan = recordFiveK()
        val workout = checkNotNull(plan.workoutOn(week = 2, day = 4))

        undoWorkoutCompletion(plan, workout).andExpect { status { isNoContent() } }
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }
        markWorkoutCompleted(plan, workout).andExpect { status { isNoContent() } }

        assertEquals(listOf(WorkoutCompleted.TYPE), recordedEvents(workout).map { it.first })
    }

    @Test
    fun `A workout that is not in the training plan is not found - no Event`() {
        val plan = recordFiveK()
        val other = TestTrainingPlans.workout(week = 1, day = 1)

        markWorkoutCompleted(plan, other).andExpect { status { isNotFound() } }
        mockMvc.post("/api/training-plans/${TestTrainingPlans.uniqueId("unknown")}/workouts/${other.id}/mark-workout-completed") {
            with(athlete())
            with(csrfToken())
        }.andExpect { status { isNotFound() } }

        assertEquals(emptyList(), recordedEvents(other))
    }

    private fun command(plan: TrainingPlan, workout: Workout, name: String) =
        "/api/training-plans/${plan.id}/workouts/${workout.id}/$name"

    private fun testAthlete() = Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))

    /**
     * Forbinder den foruddefinerede atlet med en ny nøgle hos den falske Garmin (Feature-008 CMD-02 → … → EVT-04) og
     * returnerer Garmin-kontoen, som testen lægger sine aktiviteter i.
     */
    private fun connectGarmin(): FakeGarminConnect.Account {
        val key = FakeGarminConnect.newKey()
        mockMvc.post("/api/athlete-settings/set-garmin-connect-api-key?date=$TUESDAY_WEEK_2") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"apiKey":"$key","expiry":"2027-12-31"}"""
        }.andExpect { status { isNoContent() } }
        return FakeGarminConnect.account(key)
    }

    /** Forbinder [athlete] med en ny nøgle (Feature-008) og returnerer Garmin-kontoen. */
    private fun connectGarmin(athlete: Athlete, expiry: String = "2027-12-31", today: LocalDate = TUESDAY_WEEK_2): FakeGarminConnect.Account {
        val key = FakeGarminConnect.newKey()
        manageGarminConnectAccount.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(key, expiry), today)
        return FakeGarminConnect.account(key)
    }

    private fun completeWithGarminActivity(plan: TrainingPlan, workout: Workout, garminActivityId: Long, date: LocalDate = TUESDAY_WEEK_2) =
        mockMvc.post(command(plan, workout, "complete-with-garmin-activity") + "?date=$date") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"garminActivityId":$garminActivityId}"""
        }

    private fun garminActivities(date: LocalDate) = mockMvc.get("/api/garmin-activities?date=$date") { with(athlete()) }

    private fun markWorkoutCompleted(plan: TrainingPlan, workout: Workout) =
        mockMvc.post(command(plan, workout, "mark-workout-completed")) {
            with(athlete())
            with(csrfToken())
        }

    private fun undoWorkoutCompletion(plan: TrainingPlan, workout: Workout) =
        mockMvc.post(command(plan, workout, "undo-workout-completion")) {
            with(athlete())
            with(csrfToken())
        }

    private fun setCompletedActivityDetails(plan: TrainingPlan, workout: Workout, json: String) =
        mockMvc.post(command(plan, workout, "set-completed-activity-details")) {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = json
        }

    private fun trainingPlanView(plan: TrainingPlan, date: LocalDate = LocalDate.of(2026, 11, 2)) =
        mockMvc.get("/api/training-plans/${plan.id}?date=$date") { with(athlete()) }

    private fun recordedEvents(workout: Workout): List<Pair<String, JsonNode>> =
        eventStore.readStream(WorkoutCompletion.streamId(workout.id)).map { it.type to jsonMapper.readTree(it.data) }

    private fun event(type: String, json: String): Pair<String, JsonNode> = type to jsonMapper.readTree(json)

    private companion object {
        /** Tirsdag i uge 2 i 5k-2026, der starter mandag 2. november 2026. */
        val TUESDAY_WEEK_2: LocalDate = LocalDate.of(2026, 11, 10)
    }
}
