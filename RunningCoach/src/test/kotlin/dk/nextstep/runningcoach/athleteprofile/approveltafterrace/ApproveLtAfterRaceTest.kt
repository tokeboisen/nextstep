package dk.nextstep.runningcoach.athleteprofile.approveltafterrace

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.athleteprofile.Vdot
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import dk.nextstep.runningcoach.athleteprofile.managegoals.Goals
import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalsViews
import dk.nextstep.runningcoach.athleteprofile.managegoals.ManageGoalsService
import dk.nextstep.runningcoach.athleteprofile.managegoals.PlanTestRaces
import dk.nextstep.runningcoach.athleteprofile.managegoals.SetPrimaryGoal
import dk.nextstep.runningcoach.athleteprofile.managegoals.TestRaceInput
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfileViews
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteRunningProfiles
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.CalculatedZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.HrRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.LtUpdated
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ManageRunningProfileService
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.PaceRange
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.SetLtHrAndLtPace
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.ZoneName
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompleteWorkoutService
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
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
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-007 "Approve LT after race": US-01 (CMD-01 → AGG-01 → EVT-01), SVC-01 "LT estimator" → CMD-02 → AGG-02 →
 * EVT-02, US-02 (CMD-03 → AGG-03 → EVT-03), US-03 (CMD-04 → EVT-04), the rules in section 7, VIEW-01 "Race result" and
 * VIEW-02 "LT proposal". EVT-03 is the stimulus EVT-07 in Feature-002, so Feature-002 SVC-01 "Athlete zones calculator"
 * calculates the zones (Feature-002 EVT-05).
 *
 * The scenarios have fixed dates and therefore use their own athletes with their own streams and today's date as a
 * parameter. The goal and the test races are set with Feature-006's commands on Wednesday 28 October 2026 (Plan start
 * Monday 2 November 2026), and LT with Feature-002 CMD-01. The web API belongs to the predefined athlete; those tests set
 * up their own starting point with dates from the athlete's Plan start and only look at the events they store themselves.
 */
class ApproveLtAfterRaceTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var service: ApproveLtAfterRaceService

    @Autowired
    private lateinit var estimator: LtEstimator

    @Autowired
    private lateinit var raceResults: RaceResults

    @Autowired
    private lateinit var raceResultViews: RaceResultViews

    @Autowired
    private lateinit var ltProposalViews: LtProposalViews

    @Autowired
    private lateinit var profiles: AthleteRunningProfiles

    @Autowired
    private lateinit var profileService: ManageRunningProfileService

    @Autowired
    private lateinit var profileViews: AthleteRunningProfileViews

    @Autowired
    private lateinit var goals: Goals

    @Autowired
    private lateinit var goalService: ManageGoalsService

    @Autowired
    private lateinit var goalsViews: GoalsViews

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var completeWorkoutService: CompleteWorkoutService

    private val predefined = Athletes.PREDEFINED

    /**
     * An athlete with their own stream, LT HR 169, LT pace 4:29 and max HR 189 (Feature-002 CMD-01), 10 km on Saturday
     * 6 March 2027 as the primary goal and [testRaces] as test races (Feature-006 CMD-01 and CMD-02).
     */
    private fun testAthlete(vararg testRaces: Pair<GoalDistance, LocalDate>, goal: GoalDistance = GoalDistance.TEN_KM): Athlete {
        val athlete = consented(Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23)))
        profileService.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(269), BigDecimal(189)))
        val distanceInKm = if (goal == GoalDistance.DISTANCE_IN_KM) BigDecimal(8) else null
        goalService.setPrimaryGoal(athlete, SetPrimaryGoal(goal.name, distanceInKm, MARCH_6_2027.toString()), OCTOBER_28_2026)
        if (testRaces.isNotEmpty()) {
            goalService.planTestRaces(athlete, PlanTestRaces(testRaces.map { (distance, date) -> TestRaceInput(distance.name, date.toString()) }))
        }
        return athlete
    }

    // US-01, Scenario: The athlete records a 5 km test
    @Test
    fun `The athlete records a 5 km test - CMD-01 with 5 km in 21-15 records EVT-01`() {
        // Given a 5 km test race was planned on Saturday 23 January 2027
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)

        // When the athlete performs CMD-01 "Record race result" with 5 km in 21:15
        service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275)), today = JANUARY_24_2027)

        // Then EVT-01 "Race result recorded" is recorded
        assertEquals(
            listOf(RaceResultRecorded.TYPE to json("""{"distance":"FIVE_KM","distanceInKm":null,"date":"2027-01-23","finishingTime":1275,"averageHr":null}""")),
            raceEvents(athlete, 0),
        )
    }

    // Automation, Scenario: LT pace is estimated from the result
    @Test
    fun `LT pace is estimated from the result - SVC-01 performs CMD-02 and records EVT-02 with LT pace 4-31 and no LT HR`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        // Given EVT-01 "Race result recorded" has been recorded with 5 km in 21:15
        val recorded = RaceResultRecorded(GoalDistance.FIVE_KM, null, JANUARY_23_2027, finishingTime = 1275, averageHr = null)
        raceResults.append(athlete, 0, RaceResultRecorded.TYPE, recorded)
        val before = profileVersion(athlete)

        // When SVC-01 "LT estimator" reacts
        estimator.on(RaceResultSaved(athlete, recorded))

        // Then CMD-02 "Estimate LT" is performed, and EVT-02 "LT proposed" is recorded with LT pace 4:31 and no LT HR
        assertEquals(
            listOf(LtProposed.TYPE to json("""{"proposedLtHr":null,"proposedLtPace":271,"race":{"distance":"FIVE_KM","distanceInKm":null,"date":"2027-01-23"}}""")),
            profileEvents(athlete, before),
        )
    }

    // US-02, Scenario: The athlete approves the new LT (and the stimulus EVT-07 in Feature-002)
    @Test
    fun `The athlete approves the new LT - CMD-03 sets LT pace 4-31 and records EVT-03, and Feature-002 SVC-01 records EVT-05`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        // Given EVT-02 "LT proposed" has been recorded with LT pace 4:31
        profiles.append(athlete, profileVersion(athlete), LtProposed.TYPE, LtProposed(null, 271, RaceReference(GoalDistance.FIVE_KM, null, JANUARY_23_2027)))
        val before = profileVersion(athlete)

        // When the athlete performs CMD-03 "Approve LT"
        service.approveLt(athlete)

        // Then LT Pace is 4:31, and EVT-03 "LT approved" is recorded. The proposal only has LT pace, so LT HR 169 is kept.
        assertEquals(271, profiles.load(athlete).lt?.ltPace)
        val recorded = profileEvents(athlete, before)
        assertEquals(listOf(LtApproved.TYPE, AthleteZonesCalculated.TYPE), recorded.map { it.first })
        assertEquals(json("""{"ltHr":169,"ltPace":271,"race":{"distance":"FIVE_KM","distanceInKm":null,"date":"2027-01-23"}}"""), recorded[0].second)
        // EVT-03 → Feature-002 EVT-07 → Feature-002 SVC-01 → CMD-04 → EVT-05 with the zones from the new LT pace.
        val zones = jsonMapper.treeToValue(recorded[1].second, AthleteZonesCalculated::class.java)
        assertEquals(Triple(169, 271, 189), Triple(zones.ltHr, zones.ltPace, zones.maxHr))
        assertEquals(PaceRange(266, 276), zones.zones.single { it.zone == ZoneName.THRESHOLD }.pace)
        assertNull(profiles.load(athlete).ltProposal)
    }

    // US-03, Scenario: The athlete rejects the new LT
    @Test
    fun `The athlete rejects the new LT - CMD-04 keeps LT pace 4-29 and records EVT-04`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        // Given EVT-02 "LT proposed" has been recorded with LT pace 4:31 and the current LT pace is 4:29
        profiles.append(athlete, profileVersion(athlete), LtProposed.TYPE, LtProposed(null, 271, RaceReference(GoalDistance.FIVE_KM, null, JANUARY_23_2027)))
        assertEquals(269, profiles.load(athlete).lt?.ltPace)
        val zonesBefore = profiles.load(athlete).zones
        val before = profileVersion(athlete)

        // When the athlete performs CMD-04 "Reject LT"
        service.rejectLt(athlete)

        // Then LT Pace is still 4:29, and EVT-04 "LT rejected" is recorded
        assertEquals(LtUpdated(169, 269, 189, estimated = false), profiles.load(athlete).lt)
        assertEquals(
            listOf(LtRejected.TYPE to json("""{"proposedLtHr":null,"proposedLtPace":271,"race":{"distance":"FIVE_KM","distanceInKm":null,"date":"2027-01-23"}}""")),
            profileEvents(athlete, before),
        )
        assertEquals(zonesBefore, profiles.load(athlete).zones)
        assertNull(profiles.load(athlete).ltProposal)
    }

    // Rule: "LT is never set without the athlete's approval." EVT-02 changes neither LT nor the zones (no EVT-05).
    @Test
    fun `LT is never set without the athlete's approval - CMD-01 and CMD-02 record EVT-01 and EVT-02 but no EVT-05`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        val before = profileVersion(athlete)

        service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275)), today = JANUARY_24_2027)

        assertEquals(listOf(LtProposed.TYPE), profileEvents(athlete, before).map { it.first })
        assertEquals(LtUpdated(169, 269, 189, estimated = false), profiles.load(athlete).lt)
        assertEquals(269, profiles.load(athlete).zones?.ltPace)
        assertEquals(269, profileViews.view(athlete).ltPace)
    }

    // Rule: "LT is always updated from races and test races, including the primary goal race: every recorded result
    // gives an LT proposal (CMD-02)." and "LT HR is only proposed from a 10 km race (LT HR = average HR) …".
    @Test
    fun `Every recorded result gives an LT proposal, also the primary goal race - a 10 km goal with average HR proposes LT HR - CMD-01, CMD-02`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        val before = profileVersion(athlete)

        service.recordRaceResult(athlete, RecordRaceResult("TEN_KM", "2027-03-06", BigDecimal(2640), BigDecimal(172)), today = MARCH_7_2027)

        assertEquals(
            listOf(RaceResultRecorded.TYPE to json("""{"distance":"TEN_KM","distanceInKm":null,"date":"2027-03-06","finishingTime":2640,"averageHr":172}""")),
            raceEvents(athlete, 0),
        )
        assertEquals(
            listOf(LtProposed.TYPE to json("""{"proposedLtHr":172,"proposedLtPace":271,"race":{"distance":"TEN_KM","distanceInKm":null,"date":"2027-03-06"}}""")),
            profileEvents(athlete, before),
        )

        // A primary goal with a distance in km gives LT pace only (the rule only mentions 10 km and half marathon).
        val custom = testAthlete(goal = GoalDistance.DISTANCE_IN_KM)
        service.recordRaceResult(custom, RecordRaceResult("DISTANCE_IN_KM", "2027-03-06", BigDecimal(2112), BigDecimal(170)), today = MARCH_6_2027)
        assertEquals(LtProposed(null, checkNotNull(Vdot.ltPace(8000.0, 2112 / 60.0)), RaceReference(GoalDistance.DISTANCE_IN_KM, BigDecimal(8), MARCH_6_2027)), profiles.load(custom).ltProposal)
    }

    // Rule: "EVT-03 "LT approved" makes the Athlete zones calculator calculate the zones (Manage athlete running profile)".
    // Feature-002 VIEW-01 then shows the approved LT as the athlete's current LT, and max HR is kept. Feature-006's
    // predicted time follows the new LT pace.
    @Test
    fun `After EVT-03 Feature-002 VIEW-01 shows the approved LT with the zones and max HR, and Feature-006 predicts from the new LT pace`() {
        val athlete = testAthlete()
        service.recordRaceResult(athlete, RecordRaceResult("TEN_KM", "2027-03-06", BigDecimal(2640), BigDecimal(172)), today = MARCH_7_2027)

        service.approveLt(athlete)

        val view = profileViews.view(athlete)
        assertEquals(listOf(172, 271, 189), listOf(view.ltHr, view.ltPace, view.maxHr))
        assertEquals(false, view.ltEstimated)
        assertEquals(false, view.maxHrDefault)
        val zones = profiles.load(athlete).zones!!
        assertEquals(AthleteZones.calculate(172, 271, 189), CalculatedZones(zones.zones, zones.hrZones))
        assertEquals(HrRange(165, 172), view.zones.single { it.zone == ZoneName.THRESHOLD }.hr)

        val goalsView = goalsViews.view(athlete)
        assertEquals(271, goalsView.ltPace)
        assertEquals(Vdot.predictedTime(271, 10.0), goalsView.primaryGoal?.predictedTime)
        assertEquals(1274, goalsView.predictedTimes[GoalDistance.FIVE_KM])
    }

    // Derived from the rules: a new result gives a new proposal, which replaces a proposal that is waiting (see README).
    @Test
    fun `A new proposal replaces a waiting one, and CMD-03 approves the latest - EVT-02, EVT-02, EVT-03`() {
        val athlete = testAthlete(GoalDistance.ONE_MILE to NOVEMBER_3_2026, GoalDistance.FIVE_KM to DECEMBER_1_2026)
        service.recordRaceResult(athlete, RecordRaceResult("ONE_MILE", "2026-11-03", BigDecimal(375)), today = DECEMBER_2_2026)
        service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2026-12-01", BigDecimal(1275)), today = DECEMBER_2_2026)

        assertEquals(LtProposed(null, 271, RaceReference(GoalDistance.FIVE_KM, null, DECEMBER_1_2026)), profiles.load(athlete).ltProposal)
        val before = profileVersion(athlete)
        service.approveLt(athlete)

        assertEquals(json("""{"ltHr":169,"ltPace":271,"race":{"distance":"FIVE_KM","distanceInKm":null,"date":"2026-12-01"}}"""), profileEvents(athlete, before).first().second)
    }

    // CMD-01: ordinary input validation and VIEW-01's races ("the test races and the primary goal that have been run", "until a
    // result has been recorded"). Rejected with a reason, and nothing is stored.
    @Test
    fun `CMD-01 is rejected with a reason when the race, the finishing time or the average HR cannot be used - no EVT-01`() {
        val athlete = testAthlete(GoalDistance.FIVE_KM to JANUARY_23_2027)
        val choose = "Choose a test race or the primary goal that has been run."
        val finishingTime = "Finishing time must be a whole number of seconds greater than 0."
        val averageHr = "Average HR must be a whole number greater than 0."
        val rejected = listOf(
            RecordRaceResult(null, "2027-01-23", BigDecimal(1275)) to choose,
            RecordRaceResult("TEN_KM", "2027-01-23", BigDecimal(1275)) to choose,
            RecordRaceResult("FIVE_KM", "2027-01-30", BigDecimal(1275)) to choose,
            RecordRaceResult("FIVE_KM", "not a date", BigDecimal(1275)) to choose,
            RecordRaceResult("FIVE_KM", "2027-01-23", null) to finishingTime,
            RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal.ZERO) to finishingTime,
            RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal("1275.5")) to finishingTime,
            RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275), BigDecimal.ZERO) to averageHr,
            RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275), BigDecimal("171.5")) to averageHr,
            RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(2_000_000_000)) to "The finishing time is too slow to calculate an LT pace.",
        )
        for ((command, reason) in rejected) {
            assertEquals(reason, assertFailsWith<InvalidRaceResultException> { service.recordRaceResult(athlete, command, JANUARY_24_2027) }.message)
        }
        assertEquals(
            "The test race 5 km on Saturday 23 January 2027 has not been run yet.",
            assertFailsWith<InvalidRaceResultException> {
                service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275)), LocalDate.of(2027, 1, 22))
            }.message,
        )
        assertEquals(emptyList(), raceEvents(athlete, 0))

        service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1275)), JANUARY_23_2027)
        assertEquals(
            "A result has already been recorded for the test race 5 km on Saturday 23 January 2027.",
            assertFailsWith<InvalidRaceResultException> {
                service.recordRaceResult(athlete, RecordRaceResult("FIVE_KM", "2027-01-23", BigDecimal(1280)), JANUARY_24_2027)
            }.message,
        )
        assertEquals(1, raceEvents(athlete, 0).size)
    }

    // "Run longer" (Feature-006) has no race distance and is not a race.
    @Test
    fun `Run longer is not a race - CMD-01 is rejected without EVT-01`() {
        val athlete = testAthlete()
        goalService.removePrimaryGoal(athlete)

        assertEquals(
            "Choose a test race or the primary goal that has been run.",
            assertFailsWith<InvalidRaceResultException> { service.recordRaceResult(athlete, RecordRaceResult("RUN_LONGER", "2027-03-06", BigDecimal(3600)), MARCH_7_2027) }.message,
        )
        assertEquals(emptyList(), raceEvents(athlete, 0))
    }

    // Rule: "LT is never set without the athlete's approval" – CMD-03 and CMD-04 require a proposal. CMD-03 is also
    // rejected when the zones cannot be calculated from the new LT, so EVT-03 is always followed by Feature-002 EVT-05.
    @Test
    fun `CMD-03 and CMD-04 are rejected without a proposal, and CMD-03 when the zones cannot be calculated - no EVT-03 or EVT-04`() {
        val athlete = testAthlete()
        val before = profileVersion(athlete)
        assertEquals("There is no LT proposal to approve.", assertFailsWith<InvalidLtProposalException> { service.approveLt(athlete) }.message)
        assertEquals("There is no LT proposal to reject.", assertFailsWith<InvalidLtProposalException> { service.rejectLt(athlete) }.message)
        assertEquals(emptyList(), profileEvents(athlete, before))

        // Half marathon with average HR 182 gives LT HR 190, which is not below max HR 189.
        val proposal = LtProposed(190, 265, RaceReference(GoalDistance.HALF_MARATHON, null, MARCH_6_2027))
        profiles.append(athlete, profileVersion(athlete), LtProposed.TYPE, proposal)
        val reason = "The zones cannot be calculated from the proposed LT. Max HR must be higher than LT HR, because HR zone Z5 goes from LT HR up to max HR."
        assertEquals(reason, assertFailsWith<InvalidLtProposalException> { service.approveLt(athlete) }.message)
        assertEquals(reason, ltProposalViews.view(athlete, MARCH_7_2027).proposal?.problem)
        assertEquals(proposal, profiles.load(athlete).ltProposal)

        // Without an LT HR to keep, a proposal with LT pace only cannot be approved.
        val noProfile = consented(Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23)))
        profiles.append(noProfile, 0, LtProposed.TYPE, LtProposed(null, 271, RaceReference(GoalDistance.FIVE_KM, null, JANUARY_23_2027)))
        assertEquals(
            "The proposal has LT pace only, and your running profile has no LT HR to keep. Set your LT HR in your running profile first.",
            assertFailsWith<InvalidLtProposalException> { service.approveLt(noProfile) }.message,
        )
        assertEquals(listOf(LtProposed.TYPE), profileEvents(noProfile, 0).map { it.first })
    }

    // VIEW-01: "Shows the test races and the primary goal that have been run and lets the athlete enter the result."
    @Test
    fun `VIEW-01 shows the test races and the primary goal that have been run, by date and with their results`() {
        val athlete = testAthlete(GoalDistance.ONE_MILE to NOVEMBER_3_2026, GoalDistance.FIVE_KM to DECEMBER_1_2026)

        val view = raceResultViews.view(athlete, DECEMBER_1_2026)
        assertEquals(
            listOf(
                RaceView(RaceKind.TEST_RACE, GoalDistance.ONE_MILE, null, NOVEMBER_3_2026, providesLtHr = false, recorded = false, finishingTime = null, averageHr = null),
                RaceView(RaceKind.TEST_RACE, GoalDistance.FIVE_KM, null, DECEMBER_1_2026, providesLtHr = false, recorded = false, finishingTime = null, averageHr = null),
            ),
            view.races,
        )
        assertEquals(false, view.ltProposalPending)

        service.recordRaceResult(athlete, RecordRaceResult("ONE_MILE", "2026-11-03", BigDecimal(375), BigDecimal(185)), DECEMBER_1_2026)
        val after = raceResultViews.view(athlete, MARCH_6_2027)
        assertEquals(
            listOf(
                RaceView(RaceKind.TEST_RACE, GoalDistance.ONE_MILE, null, NOVEMBER_3_2026, false, recorded = true, finishingTime = 375, averageHr = 185),
                RaceView(RaceKind.TEST_RACE, GoalDistance.FIVE_KM, null, DECEMBER_1_2026, false, recorded = false, finishingTime = null, averageHr = null),
                RaceView(RaceKind.PRIMARY_GOAL, GoalDistance.TEN_KM, null, MARCH_6_2027, providesLtHr = true, recorded = false, finishingTime = null, averageHr = null),
            ),
            after.races,
        )
        assertEquals(true, after.ltProposalPending)

        // "Run longer" is not a race.
        goalService.removePrimaryGoal(athlete)
        assertEquals(listOf(NOVEMBER_3_2026, DECEMBER_1_2026), raceResultViews.view(athlete, MARCH_7_2027).races.map { it.date })
    }

    // VIEW-02: "Shows the current and the proposed LT HR and LT pace, the change, the race it comes from and how the zones
    // will change." and the rule "The proposal is shown next to the threshold activities of the last weeks".
    @Test
    fun `VIEW-02 shows the current and proposed LT, the change, the race, the zones and the threshold activities of the last 4 weeks`() {
        val athlete = testAthlete()
        service.recordRaceResult(athlete, RecordRaceResult("TEN_KM", "2027-03-06", BigDecimal(2640), BigDecimal(172)), today = MARCH_7_2027)
        // The training plan from Monday 1 February 2027: threshold workouts before, in and after the last 4 weeks (8 February – 7 March).
        val plan = TestTrainingPlans.plan(
            TestTrainingPlans.uniqueId("lt-proposal"),
            LocalDate.of(2027, 2, 1),
            weeks = 6,
            workouts = listOf(
                TestTrainingPlans.workout(week = 1, day = 6, type = WorkoutType.THRESHOLD),
                TestTrainingPlans.workout(week = 2, day = 0, type = WorkoutType.THRESHOLD),
                TestTrainingPlans.workout(week = 3, day = 3, type = WorkoutType.THRESHOLD),
                TestTrainingPlans.workout(week = 4, day = 1, type = WorkoutType.EASY),
                TestTrainingPlans.workout(week = 5, day = 1, type = WorkoutType.THRESHOLD),
                TestTrainingPlans.workout(week = 5, day = 6, type = WorkoutType.THRESHOLD),
                TestTrainingPlans.workout(week = 6, day = 0, type = WorkoutType.THRESHOLD),
            ),
        )
        // The athlete's training plan (Feature-003): VIEW-02 reads threshold workouts in the athlete's own plan.
        trainingPlans.record(plan, athlete)
        val (beforeWindow, first, _, easy, second) = plan.workouts
        val (onToday, future) = plan.workouts.drop(5)
        // All except the threshold workout on Thursday 18 February are completed.
        for (workout in listOf(beforeWindow, first, easy, second, onToday, future)) completeWorkoutService.markWorkoutCompleted(plan.id, workout.id)
        completeWorkoutService.setCompletedActivityDetails(plan.id, first.id, CompletedActivity(2700, BigDecimal("9.5")))

        val view = ltProposalViews.view(athlete, MARCH_7_2027)

        assertEquals(CurrentLt(ltHr = 169, ltPace = 269, estimated = false, maxHr = 189, maxHrDefault = false), view.current)
        val proposal = view.proposal!!
        assertEquals(RaceSummary(RaceKind.PRIMARY_GOAL, GoalDistance.TEN_KM, null, MARCH_6_2027, finishingTime = 2640, averageHr = 172), proposal.race)
        assertEquals(listOf(172, 271, 172, 271, 189), listOf(proposal.proposedLtHr, proposal.proposedLtPace, proposal.ltHr, proposal.ltPace, proposal.maxHr))
        assertEquals(3, proposal.ltHrChange)
        assertEquals(2, proposal.ltPaceChange)
        assertNull(proposal.problem)
        val threshold = proposal.zones.single { it.zone == ZoneName.THRESHOLD }
        assertEquals(ZoneChange(ZoneName.THRESHOLD, HrRange(162, 169), PaceRange(264, 274), HrRange(165, 172), PaceRange(266, 276)), threshold)
        assertEquals(ZoneName.entries, proposal.zones.map { it.zone })

        assertEquals(LocalDate.of(2027, 2, 8), view.thresholdActivitiesFrom)
        assertEquals(
            listOf(
                ThresholdActivity(LocalDate.of(2027, 2, 8), first.title, first.pace, first.hr, 2700, BigDecimal("9.5")),
                ThresholdActivity(LocalDate.of(2027, 3, 2), second.title, second.pace, second.hr, null, null),
                ThresholdActivity(MARCH_7_2027, onToday.title, onToday.pace, onToday.hr, null, null),
            ),
            view.thresholdActivities,
        )

        // Without a proposal, VIEW-02 only shows the current LT.
        service.rejectLt(athlete)
        assertNull(ltProposalViews.view(athlete, MARCH_7_2027).proposal)
    }

    // The web API: CMD-01 and CMD-03 respond 204 for the predefined athlete, and VIEW-01, VIEW-02 and Feature-002 VIEW-01
    // follow along. The web app sends the athlete to VIEW-02 when EVT-02 has been stored.
    @Test
    fun `The athlete records a result, sees the proposal and approves it through the API - EVT-01, EVT-02, EVT-03 and Feature-002 EVT-05`() {
        val planStart = predefinedWith(GoalDistance.ONE_MILE, daysAfterPlanStart = 1)
        val race = planStart.plusDays(1)
        val today = planStart.plusDays(2)
        profileService.setLtHrAndLtPace(predefined, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(269), BigDecimal(189)))
        val before = profileVersion(predefined)

        mockMvc.get("/api/race-results?date=$today") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.races.length()") { value(1) }
            jsonPath("$.races[0].kind") { value("TEST_RACE") }
            jsonPath("$.races[0].distance") { value("ONE_MILE") }
            jsonPath("$.races[0].date") { value(race.toString()) }
            jsonPath("$.races[0].recorded") { value(false) }
            jsonPath("$.ltProposalPending") { value(false) }
        }
        command("/api/race-results/record-race-result?date=$today", """{"distance":"ONE_MILE","date":"$race","finishingTime":375,"averageHr":185}""")
            .andExpect { status { isNoContent() } }
        mockMvc.get("/api/race-results?date=$today") { with(athlete()) }.andExpect {
            jsonPath("$.races[0].recorded") { value(true) }
            jsonPath("$.races[0].finishingTime") { value(375) }
            jsonPath("$.races[0].averageHr") { value(185) }
            jsonPath("$.ltProposalPending") { value(true) }
        }
        mockMvc.get("/api/lt-proposal?date=$today") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.current.ltHr") { value(169) }
            jsonPath("$.current.ltPace") { value(269) }
            jsonPath("$.proposal.race.kind") { value("TEST_RACE") }
            jsonPath("$.proposal.race.distance") { value("ONE_MILE") }
            jsonPath("$.proposal.race.finishingTime") { value(375) }
            jsonPath("$.proposal.proposedLtHr") { value(null) }
            jsonPath("$.proposal.proposedLtPace") { value(272) }
            jsonPath("$.proposal.ltHr") { value(169) }
            jsonPath("$.proposal.ltHrChange") { value(0) }
            jsonPath("$.proposal.ltPaceChange") { value(3) }
            jsonPath("$.proposal.zones.length()") { value(9) }
            jsonPath("$.proposal.problem") { value(null) }
        }
        mockMvc.post("/api/lt-proposal/approve-lt") {
            with(athlete())
            with(csrfToken())
        }.andExpect { status { isNoContent() } }

        assertEquals(listOf(LtProposed.TYPE, LtApproved.TYPE, AthleteZonesCalculated.TYPE), profileEvents(predefined, before).map { it.first })
        mockMvc.get("/api/athlete-running-profile") { with(athlete()) }.andExpect {
            jsonPath("$.ltHr") { value(169) }
            jsonPath("$.ltPace") { value(272) }
            jsonPath("$.maxHr") { value(189) }
            jsonPath("$.zones[6].pace.fastest") { value(267) }
        }
        mockMvc.get("/api/goals") { with(athlete()) }.andExpect { jsonPath("$.ltPace") { value(272) } }
        mockMvc.get("/api/lt-proposal?date=$today") { with(athlete()) }.andExpect { jsonPath("$.proposal") { value(null) } }
    }

    @Test
    fun `The athlete rejects a proposal through the API - EVT-04, and LT stays as it is`() {
        val planStart = predefinedWith(GoalDistance.FIVE_KM, daysAfterPlanStart = 29)
        val race = planStart.plusDays(29)
        profileService.setLtHrAndLtPace(predefined, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(269), BigDecimal(189)))
        command("/api/race-results/record-race-result?date=$race", """{"distance":"FIVE_KM","date":"$race","finishingTime":1275}""")
            .andExpect { status { isNoContent() } }
        val before = profileVersion(predefined)

        mockMvc.post("/api/lt-proposal/reject-lt") {
            with(athlete())
            with(csrfToken())
        }.andExpect { status { isNoContent() } }

        assertEquals(listOf(LtRejected.TYPE), profileEvents(predefined, before).map { it.first })
        mockMvc.get("/api/athlete-running-profile") { with(athlete()) }.andExpect { jsonPath("$.ltPace") { value(269) } }
    }

    // Rejected commands respond 400 with the reason in `detail`, so VIEW-01 and VIEW-02 can show it.
    @Test
    fun `Rejected commands answer 400 with the reason in detail`() {
        command("/api/race-results/record-race-result", """{"distance":"MARATHON","date":"2026-11-03","finishingTime":375}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Choose a test race or the primary goal that has been run.") }
        }
        if (profiles.load(predefined).ltProposal == null) {
            mockMvc.post("/api/lt-proposal/approve-lt") {
                with(athlete())
                with(csrfToken())
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.detail") { value("There is no LT proposal to approve.") }
            }
        }
    }

    @Test
    fun `Race results and the LT proposal require login, and commands require the CSRF token`() {
        mockMvc.get("/api/race-results").andExpect { status { isUnauthorized() } }
        mockMvc.get("/api/lt-proposal").andExpect { status { isUnauthorized() } }
        mockMvc.post("/api/lt-proposal/approve-lt") { with(athlete()) }.andExpect { status { isForbidden() } }
        mockMvc.post("/api/lt-proposal/reject-lt") { with(athlete()) }.andExpect { status { isForbidden() } }
        mockMvc.post("/api/race-results/record-race-result") {
            with(athlete())
            contentType = MediaType.APPLICATION_JSON
            content = """{"distance":"ONE_MILE","date":"2026-11-03","finishingTime":375}"""
        }.andExpect { status { isForbidden() } }
    }

    // VIEW-01 and VIEW-02 are screens in the web app; the UI is in English.
    @Test
    fun `The web app has the views Race result and LT proposal - VIEW-01 and VIEW-02`() {
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("'#/race-result'")) }
            content { string(containsString("'#/lt-proposal'")) }
            content { string(containsString("Record race result")) }
            content { string(containsString("Approve LT")) }
            content { string(containsString("Reject LT")) }
        }
    }

    /**
     * The predefined athlete with Half marathon as the primary goal 140 days after Plan start and one test race over
     * [distance] [daysAfterPlanStart] days after Plan start. Returns Plan start, which is set by the first goal during the test run.
     */
    private fun predefinedWith(distance: GoalDistance, daysAfterPlanStart: Long): LocalDate {
        if (goals.load(predefined).primaryGoal != null) goalService.planTestRaces(predefined, PlanTestRaces(emptyList()))
        val planStart = goals.load(predefined).planStart ?: LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        goalService.setPrimaryGoal(predefined, SetPrimaryGoal("HALF_MARATHON", null, planStart.plusDays(140).toString()))
        goalService.planTestRaces(predefined, PlanTestRaces(listOf(TestRaceInput(distance.name, planStart.plusDays(daysAfterPlanStart).toString()))))
        return planStart
    }

    private fun command(path: String, body: String) =
        mockMvc.post(path) {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun profileVersion(athlete: Athlete): Long = eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).lastOrNull()?.version ?: 0L

    private fun profileEvents(athlete: Athlete, version: Long): List<Pair<String, JsonNode>> =
        eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).filter { it.version > version }.map { it.type to jsonMapper.readTree(it.data) }

    private fun raceEvents(athlete: Athlete, version: Long): List<Pair<String, JsonNode>> =
        eventStore.readStream(RaceResults.streamId(athlete)).filter { it.version > version }.map { it.type to jsonMapper.readTree(it.data) }

    private fun json(json: String): JsonNode = jsonMapper.readTree(json)

    private companion object {
        val OCTOBER_28_2026: LocalDate = LocalDate.of(2026, 10, 28)
        val NOVEMBER_3_2026: LocalDate = LocalDate.of(2026, 11, 3)
        val DECEMBER_1_2026: LocalDate = LocalDate.of(2026, 12, 1)
        val DECEMBER_2_2026: LocalDate = LocalDate.of(2026, 12, 2)
        val JANUARY_23_2027: LocalDate = LocalDate.of(2027, 1, 23)
        val JANUARY_24_2027: LocalDate = LocalDate.of(2027, 1, 24)
        val MARCH_6_2027: LocalDate = LocalDate.of(2027, 3, 6)
        val MARCH_7_2027: LocalDate = LocalDate.of(2027, 3, 7)
    }
}
