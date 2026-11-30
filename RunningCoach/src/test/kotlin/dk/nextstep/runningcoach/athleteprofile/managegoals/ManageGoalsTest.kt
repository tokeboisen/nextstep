package dk.nextstep.runningcoach.athleteprofile.managegoals

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-006 "Manage goals": US-01 (CMD-01 → EVT-02), US-02 (CMD-02 → EVT-03), US-03 (CMD-03 → EVT-04) and SVC-01
 * "Set default goal" → CMD-04 → EVT-05, the rules in section 7 and VIEW-01 "Goals".
 *
 * The scenarios have fixed dates and therefore use their own athletes with their own streams and today's date as a
 * parameter to CMD-01 (Plan start is the Monday after the first goal is set). The web API belongs to the predefined
 * athlete; those tests set up their own starting point with dates from the athlete's Plan start and only look at the
 * events they store themselves.
 */
class ManageGoalsTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var goals: Goals

    @Autowired
    private lateinit var service: ManageGoalsService

    @Autowired
    private lateinit var views: GoalsViews

    @Autowired
    private lateinit var profiles: AthleteRunningProfiles

    @Autowired
    private lateinit var profileService: ManageRunningProfileService

    private val predefined = Athletes.PREDEFINED

    private fun testAthlete() = consented(Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23)))

    // US-01, Scenario: The athlete sets a primary goal
    @Test
    fun `The athlete sets a primary goal - CMD-01 on Wednesday 28 October 2026 sets Plan start Monday 2 November 2026 and records EVT-02`() {
        val athlete = testAthlete()
        // Given the athlete has no primary goal
        assertNull(goals.load(athlete).primaryGoal)

        // When the athlete performs CMD-01 "Set primary goal" on Wednesday 28 October 2026 with 5 km on Saturday 23 January 2027
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)

        // Then Plan start is Monday 2 November 2026, and EVT-02 "Primary goal set" is recorded
        assertEquals(NOVEMBER_2_2026, goals.load(athlete).planStart)
        assertEquals(
            listOf(PrimaryGoalSet.TYPE to json("""{"distance":"FIVE_KM","distanceInKm":null,"date":"2027-01-23","planStart":"2026-11-02","targetTime":null}""")),
            eventsAfter(athlete, 0),
        )
    }

    // US-01, Scenario: A plan shorter than 4 weeks is rejected
    @Test
    fun `A plan shorter than 4 weeks is rejected - CMD-01 records no event`() {
        val athlete = testAthlete()
        // Given Plan start is Monday 2 November 2026
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-01 "Set primary goal" with 5 km on Saturday 21 November 2026
        val rejected = assertFailsWith<InvalidGoalException> { setPrimaryGoal(athlete, "FIVE_KM", LocalDate.of(2026, 11, 21), today = OCTOBER_28_2026) }

        // Then CMD-01 is rejected because the plan is shorter than 4 weeks, and no event is recorded
        assertEquals(
            "The plan is shorter than 4 weeks: the primary goal must be at least 28 days after Plan start, Monday 2 November 2026, " +
                "so on Monday 30 November 2026 or later.",
            rejected.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))
    }

    // US-02, Scenario: The athlete plans a test race
    @Test
    fun `The athlete plans a test race - CMD-02 with One mile on 3 November and 1 December 2026 records EVT-03`() {
        val athlete = testAthlete()
        // Given EVT-02 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-02 "Plan test races" with One mile on Tuesday 3 November 2026 and One mile on Tuesday 1 December 2026
        planTestRaces(athlete, "ONE_MILE" to LocalDate.of(2026, 11, 3), "ONE_MILE" to LocalDate.of(2026, 12, 1))

        // Then EVT-03 "Test races planned" is recorded
        assertEquals(
            listOf(
                TestRacesPlanned.TYPE to
                    json("""{"testRaces":[{"distance":"ONE_MILE","date":"2026-11-03"},{"distance":"ONE_MILE","date":"2026-12-01"}]}"""),
            ),
            eventsAfter(athlete, before),
        )
    }

    // US-02, Scenario: Test races too close are rejected
    @Test
    fun `Test races too close are rejected - CMD-02 with less than 28 days to the primary goal records no event`() {
        val athlete = testAthlete()
        // Given EVT-02 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-02 "Plan test races" with 10 km on Sunday 3 January 2027
        val rejected = assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "TEN_KM" to LocalDate.of(2027, 1, 3)) }

        // Then CMD-02 is rejected because there are less than 28 days to the primary goal, and no event is recorded
        assertEquals(
            "The test race 10 km on Sunday 3 January 2027 is only 20 days before the primary goal on Saturday 23 January 2027. " +
                "There must be at least 28 days from the last test race to the primary goal.",
            rejected.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))
    }

    // US-02, Scenario: A longer test race in the last 8 weeks is rejected
    @Test
    fun `A longer test race in the last 8 weeks is rejected - CMD-02 with a Half marathon on 1 May before 5 km on 1 June records no event, and the reason is given`() {
        val athlete = testAthlete()
        // Given the primary goal is 5 km on 1 June
        setPrimaryGoal(athlete, "FIVE_KM", JUNE_1_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-02 "Plan test races" with a Half marathon on 1 May
        val rejected = assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "HALF_MARATHON" to LocalDate.of(2027, 5, 1)) }

        // Then no Event is recorded, and the reason is shown (the reason that VIEW-01 shows; the API test checks `detail`)
        assertEquals(emptyList(), eventsAfter(athlete, before))
        assertEquals(
            "The test race Half marathon on Saturday 1 May 2027 is longer than the primary goal, 5 km, and only 31 days before it. " +
                "A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. " +
                "In the last 8 weeks it is the goal distance or shorter, so it also works as race-specific training.",
            rejected.message,
        )
    }

    // US-02, Scenario: A longer test race early in the plan
    @Test
    fun `A longer test race early in the plan - CMD-02 with a Half marathon on 1 March before 5 km on 1 June records EVT-03`() {
        val athlete = testAthlete()
        // Given the primary goal is 5 km on 1 June
        setPrimaryGoal(athlete, "FIVE_KM", JUNE_1_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-02 "Plan test races" with a Half marathon on 1 March
        planTestRaces(athlete, "HALF_MARATHON" to LocalDate.of(2027, 3, 1))

        // Then EVT-03 "Test races planned" is recorded
        assertEquals(
            listOf(TestRacesPlanned.TYPE to json("""{"testRaces":[{"distance":"HALF_MARATHON","date":"2027-03-01"}]}""")),
            eventsAfter(athlete, before),
        )
    }

    // US-03, Scenario: The athlete removes the primary goal (and SVC-01 "Set default goal" → CMD-04 → EVT-05)
    @Test
    fun `The athlete removes the primary goal - CMD-03 records EVT-04, and SVC-01 performs CMD-04 and records EVT-05 Run longer on 1 September`() {
        val athlete = testAthlete()
        // Given the primary goal is 10 km on 1 September
        setPrimaryGoal(athlete, "TEN_KM", SEPTEMBER_1_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        // When the athlete performs CMD-03 "Remove primary goal"
        service.removePrimaryGoal(athlete)

        // Then EVT-04 "Primary goal removed" is recorded, and the primary goal is "Run longer" on 1 September
        assertEquals(
            listOf(
                PrimaryGoalRemoved.TYPE to json("""{"distance":"TEN_KM","distanceInKm":null,"date":"2027-09-01"}"""),
                PrimaryGoalSet.TYPE to json("""{"distance":"RUN_LONGER","distanceInKm":null,"date":"2027-09-01","planStart":"2026-11-02","targetTime":null}"""),
            ),
            eventsAfter(athlete, before),
        )
        assertEquals(PrimaryGoalSet(GoalDistance.RUN_LONGER, null, SEPTEMBER_1_2027, NOVEMBER_2_2026, null), goals.load(athlete).primaryGoal)
    }

    // Rule: "Its distance is One mile, 5 km, 10 km, Half marathon or a distance in km entered by the athlete (Distance in
    // km is then required and greater than 0). A new primary goal replaces the old one."
    @Test
    fun `The primary goal is One mile, 5 km, 10 km, Half marathon or a distance in km, and a new primary goal replaces the old one - CMD-01`() {
        val athlete = testAthlete()

        for (distance in listOf("ONE_MILE", "FIVE_KM", "TEN_KM", "HALF_MARATHON")) {
            setPrimaryGoal(athlete, distance, JANUARY_23_2027, today = OCTOBER_28_2026)
            assertEquals(GoalDistance.valueOf(distance), goals.load(athlete).primaryGoal?.distance)
        }
        service.setPrimaryGoal(athlete, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal("8.0"), "2027-02-14", BigDecimal(2700)), OCTOBER_28_2026)

        assertEquals(PrimaryGoalSet(GoalDistance.DISTANCE_IN_KM, BigDecimal(8), LocalDate.of(2027, 2, 14), NOVEMBER_2_2026, 2700), goals.load(athlete).primaryGoal)
        assertEquals(listOf(PrimaryGoalSet.TYPE), eventsAfter(athlete, 0).map { it.first }.distinct())
    }

    @Test
    fun `CMD-01 is rejected with a reason when the distance, the distance in km, the date or the target time is invalid - no EVT-02`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        val before = version(athlete)
        val choose = "Choose the distance of the primary goal: One mile, 5 km, 10 km, Half marathon, Marathon or a distance in km."
        val rejected = listOf(
            SetPrimaryGoal(null, null, "2027-01-23") to choose,
            SetPrimaryGoal("ULTRA", null, "2027-01-23") to choose,
            // "Run longer" is only set by SVC-01 (CMD-04) when the primary goal is removed.
            SetPrimaryGoal("RUN_LONGER", null, "2027-01-23") to choose,
            SetPrimaryGoal("DISTANCE_IN_KM", null, "2027-01-23") to ManageGoalsService.DISTANCE_IN_KM,
            SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal.ZERO, "2027-01-23") to ManageGoalsService.DISTANCE_IN_KM,
            SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal("-7.5"), "2027-01-23") to ManageGoalsService.DISTANCE_IN_KM,
            SetPrimaryGoal("FIVE_KM", null, null) to "Enter the date of the primary goal.",
            SetPrimaryGoal("FIVE_KM", null, "2027-02-30") to "Enter the date of the primary goal.",
            SetPrimaryGoal("FIVE_KM", null, "2027-01-23", BigDecimal.ZERO) to "Target time must be a whole number of seconds greater than 0.",
            SetPrimaryGoal("FIVE_KM", null, "2027-01-23", BigDecimal("1260.5")) to "Target time must be a whole number of seconds greater than 0.",
        )

        for ((command, reason) in rejected) {
            assertEquals(reason, assertFailsWith<InvalidGoalException> { service.setPrimaryGoal(athlete, command, OCTOBER_28_2026) }.message)
        }

        assertEquals(emptyList(), eventsAfter(athlete, before))
    }

    // Rule: "The plan starts the Monday after the goal is first set (Plan start). A plan is at least 4 weeks: the date of
    // the primary goal is at least 28 days after Plan start."
    @Test
    fun `Plan start is the Monday after the goal is first set and is kept when the goal is replaced - a plan of exactly 28 days is accepted`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)

        setPrimaryGoal(athlete, "TEN_KM", LocalDate.of(2026, 11, 30), today = LocalDate.of(2026, 11, 4))

        assertEquals(PrimaryGoalSet(GoalDistance.TEN_KM, null, LocalDate.of(2026, 11, 30), NOVEMBER_2_2026, null), goals.load(athlete).primaryGoal)

        // If the first goal is set on a Monday, Plan start is the following Monday.
        val monday = testAthlete()
        setPrimaryGoal(monday, "FIVE_KM", JANUARY_23_2027, today = NOVEMBER_2_2026)
        assertEquals(LocalDate.of(2026, 11, 9), goals.load(monday).planStart)
    }

    // Rule: "Test races can only be planned when there is a primary goal."
    @Test
    fun `Test races can only be planned when there is a primary goal - CMD-02 is rejected without EVT-02`() {
        val athlete = testAthlete()

        val rejected = assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "ONE_MILE" to LocalDate.of(2026, 11, 3)) }

        assertEquals("Set a primary goal before planning test races.", rejected.message)
        assertEquals(emptyList(), eventsAfter(athlete, 0))
    }

    // Rule: "A test race is One mile, 5 km, 10 km or Half marathon, and its date is on or after Plan start."
    @Test
    fun `A test race is One mile, 5 km, 10 km or Half marathon on or after Plan start - CMD-02 is rejected otherwise`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "HALF_MARATHON", SEPTEMBER_1_2027, today = OCTOBER_28_2026)
        val before = version(athlete)
        val distances = "A test race is One mile, 5 km, 10 km or Half marathon."

        for (distance in listOf(null, "DISTANCE_IN_KM", "RUN_LONGER", "MARATHON")) {
            assertEquals(distances, assertFailsWith<InvalidGoalException> { service.planTestRaces(athlete, PlanTestRaces(listOf(TestRaceInput(distance, "2026-12-01")))) }.message)
        }
        assertEquals(
            "Each test race must have a date.",
            assertFailsWith<InvalidGoalException> { service.planTestRaces(athlete, PlanTestRaces(listOf(TestRaceInput("FIVE_KM", null)))) }.message,
        )
        assertEquals(
            "The test race 5 km on Sunday 1 November 2026 is before Plan start, Monday 2 November 2026. A test race must be on or after Plan start.",
            assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "FIVE_KM" to LocalDate.of(2026, 11, 1)) }.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))

        planTestRaces(athlete, "ONE_MILE" to NOVEMBER_2_2026, "FIVE_KM" to LocalDate.of(2026, 12, 7), "TEN_KM" to LocalDate.of(2027, 2, 1), "HALF_MARATHON" to LocalDate.of(2027, 4, 1))
        assertEquals(4, goals.load(athlete).testRaces.size)
    }

    // Rule: "There are at least 28 days between two test races ... Otherwise CMD-02 is rejected with the reason."
    @Test
    fun `There are at least 28 days between two test races - CMD-02 is rejected with the reason`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        val before = version(athlete)

        assertEquals(
            "The test races One mile on Tuesday 3 November 2026 and 5 km on Tuesday 17 November 2026 are only 14 days apart. " +
                "There must be at least 28 days between two test races.",
            assertFailsWith<InvalidGoalException> {
                planTestRaces(athlete, "FIVE_KM" to LocalDate.of(2026, 11, 17), "ONE_MILE" to LocalDate.of(2026, 11, 3))
            }.message,
        )
        assertEquals(
            "The test races One mile on Tuesday 3 November 2026 and One mile on Tuesday 3 November 2026 are on the same day. " +
                "There must be at least 28 days between two test races.",
            assertFailsWith<InvalidGoalException> {
                planTestRaces(athlete, "ONE_MILE" to LocalDate.of(2026, 11, 3), "ONE_MILE" to LocalDate.of(2026, 11, 3))
            }.message,
        )
        assertEquals(
            "The test race 10 km on Monday 25 January 2027 is not before the primary goal on Saturday 23 January 2027. " +
                "There must be at least 28 days from the last test race to the primary goal.",
            assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "TEN_KM" to LocalDate.of(2027, 1, 25)) }.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))

        // CMD-02 has all test races: they are sorted by date, and an empty list removes them all.
        planTestRaces(athlete, "FIVE_KM" to LocalDate.of(2026, 12, 26), "ONE_MILE" to LocalDate.of(2026, 11, 28))
        assertEquals(listOf(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 26)), goals.load(athlete).testRaces.map { it.date })
        planTestRaces(athlete)
        assertEquals(emptyList(), goals.load(athlete).testRaces)
    }

    // Rule: "If a new date of the primary goal leaves less than 28 days after the last test race, CMD-01 is rejected; the
    // athlete moves or removes the test race first."
    @Test
    fun `A new date of the primary goal less than 28 days after the last test race is rejected - CMD-01 records no event`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        planTestRaces(athlete, "ONE_MILE" to LocalDate.of(2026, 11, 3), "ONE_MILE" to LocalDate.of(2026, 12, 1))
        val before = version(athlete)

        val rejected = assertFailsWith<InvalidGoalException> { setPrimaryGoal(athlete, "FIVE_KM", LocalDate.of(2026, 12, 19), today = OCTOBER_28_2026) }

        assertEquals(
            "The last test race, One mile on Tuesday 1 December 2026, is only 18 days before the primary goal on Saturday 19 December 2026. " +
                "There must be at least 28 days from the last test race to the primary goal. Move or remove the test race first.",
            rejected.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))

        setPrimaryGoal(athlete, "FIVE_KM", LocalDate.of(2026, 12, 29), today = OCTOBER_28_2026)
        assertEquals(LocalDate.of(2026, 12, 29), goals.load(athlete).primaryGoal?.date)
    }

    // Rule: "A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal.
    // In the last 8 weeks ... a test race is the goal distance or shorter."
    @Test
    fun `A test race longer than the goal must be more than 56 days before it, and the goal distance or shorter is always accepted - CMD-02`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JUNE_1_2027, today = OCTOBER_28_2026)

        assertEquals(
            "The test race 10 km on Tuesday 6 April 2027 is longer than the primary goal, 5 km, and only 56 days before it. " +
                "A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. " +
                "In the last 8 weeks it is the goal distance or shorter, so it also works as race-specific training.",
            assertFailsWith<InvalidGoalException> { planTestRaces(athlete, "TEN_KM" to LocalDate.of(2027, 4, 6)) }.message,
        )
        planTestRaces(athlete, "TEN_KM" to LocalDate.of(2027, 4, 5))
        planTestRaces(athlete, "ONE_MILE" to LocalDate.of(2027, 4, 6), "FIVE_KM" to LocalDate.of(2027, 5, 4))
        assertEquals(2, goals.load(athlete).testRaces.size)

        // With a distance in km, the test race is compared with that distance.
        val custom = testAthlete()
        service.setPrimaryGoal(custom, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal(8), JUNE_1_2027.toString()), OCTOBER_28_2026)
        assertEquals(
            "The test race 10 km on Saturday 1 May 2027 is longer than the primary goal, 8 km, and only 31 days before it. " +
                "A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. " +
                "In the last 8 weeks it is the goal distance or shorter, so it also works as race-specific training.",
            assertFailsWith<InvalidGoalException> { planTestRaces(custom, "TEN_KM" to LocalDate.of(2027, 5, 1)) }.message,
        )
        planTestRaces(custom, "FIVE_KM" to LocalDate.of(2027, 5, 1))
    }

    // Rule: "When the primary goal is removed, the standard goal "Run longer" becomes the primary goal ... The planned
    // test races stay. "Run longer" cannot be removed; it is replaced when the athlete sets a new primary goal with CMD-01."
    @Test
    fun `The test races stay when the primary goal is removed, and Run longer cannot be removed but is replaced by CMD-01`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "TEN_KM", SEPTEMBER_1_2027, today = OCTOBER_28_2026)
        planTestRaces(athlete, "FIVE_KM" to LocalDate.of(2027, 3, 6), "TEN_KM" to LocalDate.of(2027, 6, 5))

        service.removePrimaryGoal(athlete)

        assertEquals(listOf(TestRace(GoalDistance.FIVE_KM, LocalDate.of(2027, 3, 6)), TestRace(GoalDistance.TEN_KM, LocalDate.of(2027, 6, 5))), goals.load(athlete).testRaces)
        val before = version(athlete)
        assertEquals(
            "Run longer cannot be removed. It is replaced when you set a new primary goal.",
            assertFailsWith<InvalidGoalException> { service.removePrimaryGoal(athlete) }.message,
        )
        assertEquals(emptyList(), eventsAfter(athlete, before))

        setPrimaryGoal(athlete, "HALF_MARATHON", LocalDate.of(2027, 10, 3), today = LocalDate.of(2027, 1, 4))
        assertEquals(PrimaryGoalSet(GoalDistance.HALF_MARATHON, null, LocalDate.of(2027, 10, 3), NOVEMBER_2_2026, null), goals.load(athlete).primaryGoal)
    }

    @Test
    fun `There is no primary goal to remove before the first goal is set - CMD-03 records no event`() {
        val athlete = testAthlete()

        assertEquals("There is no primary goal to remove.", assertFailsWith<InvalidGoalException> { service.removePrimaryGoal(athlete) }.message)
        assertEquals(emptyList(), eventsAfter(athlete, 0))
    }

    // "Run longer" is a generic goal without a race distance, so a test race cannot be longer than the goal (see README).
    @Test
    fun `With Run longer a test race is not compared with a goal distance - CMD-02 records EVT-03`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", SEPTEMBER_1_2027, today = OCTOBER_28_2026)
        service.removePrimaryGoal(athlete)
        val before = version(athlete)

        planTestRaces(athlete, "HALF_MARATHON" to LocalDate.of(2027, 8, 1))

        assertEquals(listOf(TestRacesPlanned.TYPE), eventsAfter(athlete, before).map { it.first })
    }

    // Rule: "The primary goal can have a target time. It is optional and only shown in VIEW-01 next to the predicted time
    // from the current LT pace." and B12 (the predicted time with the VDOT formula).
    @Test
    fun `VIEW-01 shows the target time next to the predicted time from the current LT pace`() {
        val athlete = testAthlete()
        service.setPrimaryGoal(athlete, SetPrimaryGoal("FIVE_KM", null, JANUARY_23_2027.toString(), BigDecimal(1260)), OCTOBER_28_2026)

        assertEquals(null, views.view(athlete).primaryGoal?.predictedTime)

        profileService.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(271), BigDecimal(189)))
        val view = views.view(athlete)

        assertEquals(1260, view.primaryGoal?.targetTime)
        assertEquals(1274, view.primaryGoal?.predictedTime)
        assertEquals(271, view.ltPace)
        assertEquals(mapOf(GoalDistance.ONE_MILE to 374, GoalDistance.FIVE_KM to 1274, GoalDistance.TEN_KM to 2642, GoalDistance.HALF_MARATHON to 5855, GoalDistance.MARATHON to 12175), view.predictedTimes)

        // "Run longer" has no race distance and therefore no predicted time.
        service.removePrimaryGoal(athlete)
        assertEquals(PrimaryGoalView(GoalDistance.RUN_LONGER, null, JANUARY_23_2027, 12, null, null), views.view(athlete).primaryGoal)
    }

    // VIEW-01: "Shows the primary goal, the planned test races and the length of the plan in weeks. Test races are listed
    // by date with the weeks between them and to the primary goal."
    @Test
    fun `VIEW-01 shows the primary goal, the test races by date with the days between them and to the goal, and the plan in weeks`() {
        val planStart = predefinedWith("FIVE_KM", daysAfterPlanStart = 82)
        val goalDate = planStart.plusDays(82)
        command("set-primary-goal", """{"distance":"TEN_KM","date":"$goalDate","targetTime":2700}""").andExpect { status { isNoContent() } }
        command("plan-test-races", """{"testRaces":[{"distance":"FIVE_KM","date":"${planStart.plusDays(29)}"},{"distance":"ONE_MILE","date":"${planStart.plusDays(1)}"}]}""")
            .andExpect { status { isNoContent() } }
        val ltPace = profiles.load(predefined).let { it.zones?.ltPace ?: it.lt?.ltPace }!!

        mockMvc.get(API) { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.primaryGoal.distance") { value("TEN_KM") }
            jsonPath("$.primaryGoal.date") { value(goalDate.toString()) }
            jsonPath("$.primaryGoal.week") { value(12) }
            jsonPath("$.primaryGoal.targetTime") { value(2700) }
            jsonPath("$.primaryGoal.predictedTime") { value(Vdot.predictedTime(ltPace, 10.0)) }
            jsonPath("$.planStart") { value(planStart.toString()) }
            jsonPath("$.planStartSaved") { value(true) }
            jsonPath("$.planWeeks") { value(12) }
            jsonPath("$.testRaces.length()") { value(2) }
            jsonPath("$.testRaces[0].distance") { value("ONE_MILE") }
            jsonPath("$.testRaces[0].date") { value(planStart.plusDays(1).toString()) }
            jsonPath("$.testRaces[0].week") { value(1) }
            jsonPath("$.testRaces[0].daysToNext") { value(28) }
            jsonPath("$.testRaces[1].distance") { value("FIVE_KM") }
            jsonPath("$.testRaces[1].week") { value(5) }
            jsonPath("$.testRaces[1].daysToNext") { value(53) }
            jsonPath("$.ltPace") { value(ltPace) }
            jsonPath("$.predictedTimes.FIVE_KM") { value(Vdot.predictedTime(ltPace, 5.0)) }
        }
    }

    @Test
    fun `Before the first goal VIEW-01 has no primary goal and shows the Plan start a goal set today gets`() {
        val view = views.view(testAthlete())

        assertNull(view.primaryGoal)
        assertEquals(false, view.planStartSaved)
        assertEquals(LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)), view.planStart)
        assertNull(view.planWeeks)
        assertEquals(emptyList(), view.testRaces)
    }

    // The web API: CMD-01, CMD-02 and CMD-03 respond 204 and store events in the stream goal:<username>.
    @Test
    fun `The athlete sets a goal, plans test races and removes the goal through the API - EVT-02, EVT-03, EVT-04 and EVT-05`() {
        val planStart = predefinedWith("HALF_MARATHON", daysAfterPlanStart = 140)
        val before = version(predefined)
        val goalDate = planStart.plusDays(140)

        command("set-primary-goal", """{"distance":"DISTANCE_IN_KM","distanceInKm":15,"date":"$goalDate"}""").andExpect { status { isNoContent() } }
        command("plan-test-races", """{"testRaces":[{"distance":"TEN_KM","date":"${planStart.plusDays(60)}"}]}""").andExpect { status { isNoContent() } }
        mockMvc.post("$API/remove-primary-goal") {
            with(athlete())
            with(csrfToken())
        }.andExpect { status { isNoContent() } }

        assertEquals(
            listOf(
                PrimaryGoalSet.TYPE to json("""{"distance":"DISTANCE_IN_KM","distanceInKm":15,"date":"$goalDate","planStart":"$planStart","targetTime":null}"""),
                TestRacesPlanned.TYPE to json("""{"testRaces":[{"distance":"TEN_KM","date":"${planStart.plusDays(60)}"}]}"""),
                PrimaryGoalRemoved.TYPE to json("""{"distance":"DISTANCE_IN_KM","distanceInKm":15,"date":"$goalDate"}"""),
                PrimaryGoalSet.TYPE to json("""{"distance":"RUN_LONGER","distanceInKm":null,"date":"$goalDate","planStart":"$planStart","targetTime":null}"""),
            ),
            eventsAfter(predefined, before),
        )
        mockMvc.get(API) { with(athlete()) }.andExpect {
            jsonPath("$.primaryGoal.distance") { value("RUN_LONGER") }
            jsonPath("$.primaryGoal.predictedTime") { value(null) }
            jsonPath("$.testRaces.length()") { value(1) }
        }
    }

    // "Otherwise CMD-0x is rejected with the reason": the API responds 400 with the reason in `detail`, so VIEW-01 can show it.
    @Test
    fun `Rejected commands answer 400 with the reason in detail, and no event is recorded`() {
        val planStart = predefinedWith("FIVE_KM", daysAfterPlanStart = 82)
        val goalDate = planStart.plusDays(82)
        val halfMarathon = goalDate.minusDays(31)
        val before = version(predefined)

        command("plan-test-races", """{"testRaces":[{"distance":"HALF_MARATHON","date":"$halfMarathon"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") {
                value(
                    "The test race Half marathon on ${ManageGoalsService.date(halfMarathon)} is longer than the primary goal, 5 km, and only 31 days " +
                        "before it. A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. " +
                        "In the last 8 weeks it is the goal distance or shorter, so it also works as race-specific training.",
                )
            }
        }
        command("set-primary-goal", """{"distance":"FIVE_KM","date":"${planStart.plusDays(27)}"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") {
                value(
                    "The plan is shorter than 4 weeks: the primary goal must be at least 28 days after Plan start, ${ManageGoalsService.date(planStart)}, " +
                        "so on ${ManageGoalsService.date(planStart.plusDays(28))} or later.",
                )
            }
        }
        command("set-primary-goal", """{"distance":"RUN_LONGER","date":"$goalDate"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Choose the distance of the primary goal: One mile, 5 km, 10 km, Half marathon, Marathon or a distance in km.") }
        }
        command("plan-test-races", """{"testRaces":[{"distance":"FIVE_KM","date":"not a date"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Each test race must have a date.") }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    @Test
    fun `Goals require login, and commands require the CSRF token`() {
        mockMvc.get(API).andExpect { status { isUnauthorized() } }
        mockMvc.post("$API/remove-primary-goal") { with(athlete()) }.andExpect { status { isForbidden() } }
        mockMvc.post("$API/set-primary-goal") {
            with(athlete())
            contentType = MediaType.APPLICATION_JSON
            content = """{"distance":"FIVE_KM","date":"2027-01-23"}"""
        }.andExpect { status { isForbidden() } }
    }

    // Rule (VIEW-01): "Goals is the tab "Goals" in the bottom menu. The UI is in English."
    @Test
    fun `Goals is the tab Goals in the bottom menu - VIEW-01`() {
        mockMvc.get("/index.html") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("""<button class="tab" id="tab-goals" onclick="go('#/goals')">Goals</button>""")) }
        }
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("Plan test races")) }
        }
    }

    // Scenario: A distance in km must be whole km
    @Test
    fun `A distance in km must be whole km - CMD-01 with 7_5 km is rejected`() {
        val athlete = testAthlete()

        val e = assertFailsWith<InvalidGoalException> {
            service.setPrimaryGoal(athlete, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal("7.5"), JANUARY_23_2027.toString()), OCTOBER_28_2026)
        }

        assertEquals(ManageGoalsService.DISTANCE_IN_KM, e.message)
        assertFailsWith<InvalidGoalException> {
            service.setPrimaryGoal(athlete, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal(101), JANUARY_23_2027.toString()), OCTOBER_28_2026)
        }
        assertEquals(0L, version(athlete))
        service.setPrimaryGoal(athlete, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal(12), JANUARY_23_2027.toString()), OCTOBER_28_2026)
        assertEquals(BigDecimal(12), goals.load(athlete).primaryGoal?.distanceInKm)
    }

    // Scenario: The athlete sets an ultra race as the primary goal
    @Test
    fun `The athlete sets an ultra race as the primary goal - CMD-01 with 100 km records EVT-02`() {
        val athlete = testAthlete()

        service.setPrimaryGoal(athlete, SetPrimaryGoal("DISTANCE_IN_KM", BigDecimal(100), LocalDate.of(2027, 6, 12).toString()), OCTOBER_28_2026)

        assertEquals(BigDecimal(100), goals.load(athlete).primaryGoal?.distanceInKm)
    }

    // Scenario: The athlete sets a marathon as the primary goal
    @Test
    fun `The athlete sets a marathon as the primary goal - CMD-01 records EVT-02 with Marathon`() {
        val athlete = testAthlete()

        setPrimaryGoal(athlete, "MARATHON", LocalDate.of(2027, 4, 18), today = OCTOBER_28_2026)

        assertEquals(GoalDistance.MARATHON, goals.load(athlete).primaryGoal?.distance)
        assertEquals(true, views.view(athlete).primaryGoal?.predictedTime != null || profiles.load(athlete).zones == null)
    }

    // US-04, Scenario: The athlete sets Plan start
    @Test
    fun `The athlete sets Plan start - CMD-05 on Monday 9 November 2026 with Monday 9 November 2026 records EVT-06`() {
        val athlete = testAthlete()
        // Given the primary goal is 5 km on Saturday 23 January 2027 and Plan start is Monday 16 November 2026
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = NOVEMBER_9_2026)
        assertEquals(NOVEMBER_16_2026, goals.load(athlete).planStart)
        val version = version(athlete)

        // When the athlete performs CMD-05 "Set plan start" on Monday 9 November 2026 with Monday 9 November 2026
        service.setPlanStart(athlete, SetPlanStart(NOVEMBER_9_2026.toString()), today = NOVEMBER_9_2026)

        // Then EVT-06 "Plan start set" is recorded, and Plan start is Monday 9 November 2026
        assertEquals(listOf(PlanStartSet.TYPE to json("""{"planStart":"2026-11-09"}""")), eventsAfter(athlete, version))
        assertEquals(NOVEMBER_9_2026, goals.load(athlete).planStart)
        assertEquals(11, views.view(athlete).planWeeks)
        // A new primary goal keeps Plan start.
        setPrimaryGoal(athlete, "TEN_KM", JANUARY_23_2027, today = NOVEMBER_9_2026)
        assertEquals(NOVEMBER_9_2026, goals.load(athlete).primaryGoal?.planStart)
    }

    // US-04, Scenario: Plan start in the past or not on a Monday is rejected
    @Test
    fun `Plan start in the past or not on a Monday is rejected - CMD-05 records no event`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = NOVEMBER_9_2026)
        val version = version(athlete)

        // Given today is Wednesday 11 November 2026
        for (planStart in listOf(NOVEMBER_9_2026, LocalDate.of(2026, 11, 17))) {
            // When the athlete performs CMD-05 "Set plan start" with Monday 9 November 2026 or Tuesday 17 November 2026
            val e = assertFailsWith<InvalidGoalException> {
                service.setPlanStart(athlete, SetPlanStart(planStart.toString()), today = LocalDate.of(2026, 11, 11))
            }
            // Then CMD-05 is rejected because Plan start must be a Monday on or after today
            assertEquals(ManageGoalsService.planStartNotMonday(planStart), e.message)
        }
        assertFailsWith<InvalidGoalException> { service.setPlanStart(athlete, SetPlanStart(null), today = NOVEMBER_9_2026) }
        // And no event is recorded
        assertEquals(emptyList(), eventsAfter(athlete, version))
    }

    // US-04, Scenario: Plan start that makes the plan shorter than 4 weeks is rejected
    @Test
    fun `Plan start that makes the plan shorter than 4 weeks is rejected - CMD-05 records no event`() {
        val athlete = testAthlete()
        // Given the primary goal is 5 km on Saturday 5 December 2026
        setPrimaryGoal(athlete, "FIVE_KM", DECEMBER_5_2026, today = OCTOBER_28_2026)
        val version = version(athlete)

        // When the athlete performs CMD-05 "Set plan start" with Monday 16 November 2026
        val e = assertFailsWith<InvalidGoalException> {
            service.setPlanStart(athlete, SetPlanStart(NOVEMBER_16_2026.toString()), today = NOVEMBER_9_2026)
        }

        // Then CMD-05 is rejected because the plan is shorter than 4 weeks, and no event is recorded
        assertEquals(ManageGoalsService.planStartTooLate(NOVEMBER_16_2026, DECEMBER_5_2026), e.message)
        assertEquals(emptyList(), eventsAfter(athlete, version))
    }

    // Rule: "no test race may be before Plan start. Otherwise CMD-05 is rejected with the reason"
    @Test
    fun `Plan start after a test race is rejected - CMD-05 records no event`() {
        val athlete = testAthlete()
        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = OCTOBER_28_2026)
        planTestRaces(athlete, "ONE_MILE" to NOVEMBER_17_2026)
        val version = version(athlete)

        val e = assertFailsWith<InvalidGoalException> {
            service.setPlanStart(athlete, SetPlanStart(NOVEMBER_23_2026.toString()), today = NOVEMBER_9_2026)
        }

        assertEquals(ManageGoalsService.beforePlanStart(TestRace(GoalDistance.ONE_MILE, NOVEMBER_17_2026), NOVEMBER_23_2026), e.message)
        assertEquals(emptyList(), eventsAfter(athlete, version))
    }

    // Rule: "Without a primary goal, Plan start is used when the first goal is set."
    @Test
    fun `Plan start set before the first goal is used by CMD-01`() {
        val athlete = testAthlete()
        service.setPlanStart(athlete, SetPlanStart(NOVEMBER_23_2026.toString()), today = NOVEMBER_9_2026)

        setPrimaryGoal(athlete, "FIVE_KM", JANUARY_23_2027, today = NOVEMBER_9_2026)

        assertEquals(NOVEMBER_23_2026, goals.load(athlete).primaryGoal?.planStart)
        assertTrue(views.view(athlete).planStartSaved)
    }

    // The web API: CMD-05 answers 400 with the reason in detail.
    @Test
    fun `POST set-plan-start with a date that is not a Monday answers 400 with the reason`() {
        val tuesday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.TUESDAY))
        command("set-plan-start", """{"planStart":"$tuesday"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(ManageGoalsService.planStartNotMonday(tuesday)) }
        }
    }

    /**
     * The predefined athlete without test races and with [distance] as the primary goal [daysAfterPlanStart] days after
     * Plan start. Returns Plan start, which is set by the first goal the athlete got during the test run.
     */
    private fun predefinedWith(distance: String, daysAfterPlanStart: Long): LocalDate {
        if (goals.load(predefined).primaryGoal != null) service.planTestRaces(predefined, PlanTestRaces(emptyList()))
        val planStart = goals.load(predefined).planStart ?: LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        service.setPrimaryGoal(predefined, SetPrimaryGoal(distance, null, planStart.plusDays(daysAfterPlanStart).toString()))
        return planStart
    }

    private fun setPrimaryGoal(athlete: Athlete, distance: String, date: LocalDate, today: LocalDate) =
        service.setPrimaryGoal(athlete, SetPrimaryGoal(distance, null, date.toString()), today)

    private fun planTestRaces(athlete: Athlete, vararg testRaces: Pair<String, LocalDate>) =
        service.planTestRaces(athlete, PlanTestRaces(testRaces.map { (distance, date) -> TestRaceInput(distance, date.toString()) }))

    private fun command(name: String, body: String) =
        mockMvc.post("$API/$name") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun version(athlete: Athlete): Long = eventStore.readStream(Goals.streamId(athlete)).lastOrNull()?.version ?: 0L

    private fun eventsAfter(athlete: Athlete, version: Long): List<Pair<String, JsonNode>> =
        eventStore.readStream(Goals.streamId(athlete)).filter { it.version > version }.map { it.type to jsonMapper.readTree(it.data) }

    private fun json(json: String): JsonNode = jsonMapper.readTree(json)

    private companion object {
        const val API = "/api/goals"
        val OCTOBER_28_2026: LocalDate = LocalDate.of(2026, 10, 28)
        val NOVEMBER_2_2026: LocalDate = LocalDate.of(2026, 11, 2)
        val NOVEMBER_9_2026: LocalDate = LocalDate.of(2026, 11, 9)
        val NOVEMBER_16_2026: LocalDate = LocalDate.of(2026, 11, 16)
        val NOVEMBER_17_2026: LocalDate = LocalDate.of(2026, 11, 17)
        val NOVEMBER_23_2026: LocalDate = LocalDate.of(2026, 11, 23)
        val DECEMBER_5_2026: LocalDate = LocalDate.of(2026, 12, 5)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
        val JUNE_1_2027: LocalDate = LocalDate.of(2027, 6, 1)
        val SEPTEMBER_1_2027: LocalDate = LocalDate.of(2027, 9, 1)
    }
}
