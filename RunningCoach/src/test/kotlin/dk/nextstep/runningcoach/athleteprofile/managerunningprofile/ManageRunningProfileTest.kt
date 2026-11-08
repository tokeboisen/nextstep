package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlanImport
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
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
 * Feature-002 "Manage athlete running profile": US-01 (CMD-01 → EVT-02), US-02 (CMD-02 → EVT-03), US-03
 * (CMD-03 → EVT-04) og SVC-01 → CMD-04 → EVT-05 fra EVT-02 og fra stimulussen EVT-07.
 *
 * Web-API'et hører til den foruddefinerede atlet, som alle testklasser deler; testene sætter derfor selv deres
 * udgangspunkt og ser kun på de events, de selv gemmer. Test af SVC-01, seed og default-værdier bruger egne atleter
 * med egne streams.
 */
class ManageRunningProfileTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var profiles: AthleteRunningProfiles

    @Autowired
    private lateinit var service: ManageRunningProfileService

    @Autowired
    private lateinit var calculator: AthleteZonesCalculator

    @Autowired
    private lateinit var seed: RunningProfileSeed

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    @Autowired
    private lateinit var trainingPlanImport: TrainingPlanImport

    private val predefined = Athletes.PREDEFINED

    /** En atlet med sin egen stream, der fylder 48 år i dag, så default max HR er 174 (208 − 0,7 × 48 = 174,4). */
    private fun testAthlete() = Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.now().minusYears(48))

    // US-01, Scenario: The athlete sets LT HR and LT pace
    @Test
    fun `The athlete sets LT HR and LT pace - CMD-01 records EVT-02, and SVC-01 records EVT-05`() {
        // Given the athlete has a running profile
        assertTrue(profiles.exists(predefined))
        val before = version(predefined)

        setLtHrAndLtPace("""{"ltHr":169,"ltPace":269,"maxHr":189}""").andExpect { status { isNoContent() } }

        val recorded = eventsAfter(predefined, before)
        assertEquals(listOf(LtUpdated.TYPE, AthleteZonesCalculated.TYPE), recorded.map { it.first })
        assertEquals(json("""{"ltHr":169,"ltPace":269,"maxHr":189,"estimated":false}"""), recorded[0].second)
    }

    // US-02 (intet scenarie): CMD-02 → EVT-03
    @Test
    fun `The athlete sets the current weekly distance - CMD-02 records EVT-03`() {
        val before = version(predefined)

        setCurrentWeeklyDistance("""{"weeklyDistance":27.5}""").andExpect { status { isNoContent() } }

        assertEquals(listOf(WeeklyDistanceSet.TYPE to json("""{"weeklyDistance":27.5}""")), eventsAfter(predefined, before))
    }

    // US-03, Scenario: The athlete sets the available days
    @Test
    fun `The athlete sets the available days - CMD-03 records EVT-04`() {
        // Given the athlete has a running profile
        assertTrue(profiles.exists(predefined))
        val before = version(predefined)

        setAvailableDays(
            """{"days":[
              {"day":"TUESDAY","focus":"SPEED"},
              {"day":"THURSDAY","focus":"THRESHOLD_TEMPO"},
              {"day":"SATURDAY","focus":"LONG_RUN"},
              {"day":"WEDNESDAY","focus":"EASY_RUN"},
              {"day":"SUNDAY","focus":"EASY_RUN"}]}""",
        ).andExpect { status { isNoContent() } }

        assertEquals(
            listOf(
                AvailableDaysSet.TYPE to json(
                    """{"days":[
                      {"day":"TUESDAY","focus":"SPEED","secondarySession":false},
                      {"day":"WEDNESDAY","focus":"EASY_RUN","secondarySession":false},
                      {"day":"THURSDAY","focus":"THRESHOLD_TEMPO","secondarySession":false},
                      {"day":"SATURDAY","focus":"LONG_RUN","secondarySession":false},
                      {"day":"SUNDAY","focus":"EASY_RUN","secondarySession":false}]}""",
                ),
            ),
            eventsAfter(predefined, before),
        )
    }

    // Automation, Scenario: The zones are calculated from LT HR
    @Test
    fun `The zones are calculated from LT HR - SVC-01 performs CMD-04 and records EVT-05 after EVT-02`() {
        val athlete = testAthlete()
        // Given EVT-02 "LT updated" has been recorded with LT HR 169
        val ltUpdated = LtUpdated(ltHr = 169, ltPace = 269, maxHr = 189, estimated = false)
        profiles.append(athlete, 0, LtUpdated.TYPE, ltUpdated)

        // When SVC-01 "Athlete zones calculator" reacts
        calculator.on(LtUpdatedRecorded(athlete, ltUpdated))

        // Then CMD-04 "Calculate athlete zones" is performed, and EVT-05 "Athlete zones calculated" is recorded
        // with Easy/long 130–145 and Threshold 162–169
        val recorded = eventsAfter(athlete, 1)
        assertEquals(listOf(AthleteZonesCalculated.TYPE), recorded.map { it.first })
        val zones = jsonMapper.treeToValue(recorded.single().second, AthleteZonesCalculated::class.java)
        assertEquals(HrRange(130, 145), zones.zones.single { it.zone == ZoneName.EASY_LONG }.hr)
        assertEquals(HrRange(162, 169), zones.zones.single { it.zone == ZoneName.THRESHOLD }.hr)
        assertEquals(AthleteZones.calculate(169, 269, 189), CalculatedZones(zones.zones, zones.garminZones))
        assertEquals(Triple(169, 269, 189), Triple(zones.ltHr, zones.ltPace, zones.maxHr))
    }

    // SVC-01 reagerer på stimulussen EVT-07 "LT approved" (Feature-007 EVT-03). Hele forløbet fra Feature-007 CMD-03 testes i
    // ApproveLtAfterRaceTest.
    @Test
    fun `LT approved makes SVC-01 calculate the zones - EVT-07 leads to CMD-04 and EVT-05`() {
        val athlete = testAthlete()
        service.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(BigDecimal(169), BigDecimal(269), BigDecimal(189)))
        val before = version(athlete)

        calculator.onLtApproved(athlete, ltHr = 169, ltPace = 271)

        val recorded = eventsAfter(athlete, before)
        assertEquals(listOf(AthleteZonesCalculated.TYPE), recorded.map { it.first })
        val zones = jsonMapper.treeToValue(recorded.single().second, AthleteZonesCalculated::class.java)
        assertEquals(PaceRange(266, 276), zones.zones.single { it.zone == ZoneName.THRESHOLD }.pace)
        assertEquals(189, zones.maxHr)
    }

    // Feature-001 (AGG-01): den foruddefinerede atlets startværdier gemmes ved første opstart som Feature-002's events.
    @Test
    fun `The predefined athlete starts with LT HR 169, LT pace 4-29, max HR 189 and 25 km - EVT-02, EVT-05 and EVT-03`() {
        val first = eventStore.readStream(AthleteRunningProfiles.streamId(predefined)).take(3).map { it.type to jsonMapper.readTree(it.data) }

        assertEquals(listOf(LtUpdated.TYPE, AthleteZonesCalculated.TYPE, WeeklyDistanceSet.TYPE), first.map { it.first })
        assertEquals(json("""{"ltHr":169,"ltPace":269,"maxHr":189,"estimated":false}"""), first[0].second)
        assertEquals(json("""{"weeklyDistance":25}"""), first[2].second)
        val zones = jsonMapper.treeToValue(first[1].second, AthleteZonesCalculated::class.java)
        assertEquals(AthleteZones.calculate(169, 269, 189), CalculatedZones(zones.zones, zones.garminZones))
    }

    @Test
    fun `The start values are only recorded when the athlete has no running profile, and available days are not set`() {
        val athlete = testAthlete()

        assertTrue(seed.seedIfNoProfile(athlete))
        assertEquals(false, seed.seedIfNoProfile(athlete))

        assertEquals(listOf(LtUpdated.TYPE, AthleteZonesCalculated.TYPE, WeeklyDistanceSet.TYPE), eventsAfter(athlete, 0).map { it.first })
        assertEquals(null, profiles.load(athlete).availableDays)
    }

    // VIEW-01: atletens running profile med zoner og Garmin-zoner.
    @Test
    fun `VIEW-01 shows LT, max HR, weekly distance, available days and the zones`() {
        setLtHrAndLtPace("""{"ltHr":169,"ltPace":269,"maxHr":189}""").andExpect { status { isNoContent() } }
        setCurrentWeeklyDistance("""{"weeklyDistance":25}""").andExpect { status { isNoContent() } }
        setAvailableDays("""{"days":[{"day":"TUESDAY","focus":"SPEED","secondarySession":true},{"day":"SATURDAY","focus":"LONG_RUN"}]}""")
            .andExpect { status { isNoContent() } }

        mockMvc.get(API) { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.ltHr") { value(169) }
            jsonPath("$.ltPace") { value(269) }
            jsonPath("$.ltEstimated") { value(false) }
            jsonPath("$.maxHr") { value(189) }
            jsonPath("$.maxHrDefault") { value(false) }
            jsonPath("$.weeklyDistance") { value(25) }
            jsonPath("$.availableDays.length()") { value(2) }
            jsonPath("$.availableDays[0].day") { value("TUESDAY") }
            jsonPath("$.availableDays[0].focus") { value("SPEED") }
            jsonPath("$.availableDays[0].secondarySession") { value(true) }
            jsonPath("$.zones.length()") { value(9) }
            jsonPath("$.zones[0].zone") { value("RECOVERY") }
            jsonPath("$.zones[0].ltHrPercent.to") { value(77) }
            jsonPath("$.zones[0].hr.from") { value(null) }
            jsonPath("$.zones[0].hr.to") { value(129) }
            jsonPath("$.zones[0].pace.fastest") { value(374) }
            jsonPath("$.zones[1].zone") { value("EASY_LONG") }
            jsonPath("$.zones[1].hr.from") { value(130) }
            jsonPath("$.zones[1].hr.to") { value(145) }
            jsonPath("$.zones[6].zone") { value("THRESHOLD") }
            jsonPath("$.zones[6].hr.from") { value(162) }
            jsonPath("$.zones[6].hr.to") { value(169) }
            jsonPath("$.zones[7].zone") { value("SHORT_THRESHOLD_PIECES") }
            jsonPath("$.zones[7].hr") { value(null) }
            jsonPath("$.zones[7].ltHrPercent") { value(null) }
            jsonPath("$.garminZones[4].zone") { value("Z5") }
            jsonPath("$.garminZones[4].hr.from") { value(170) }
            jsonPath("$.garminZones[4].hr.to") { value(189) }
        }
    }

    // Regel B9: "Max HR is optional ... Without it, the default max HR (208 − 0.7 × age) is used."
    @Test
    fun `Without max HR the default max HR is the upper limit of Garmin zone Z5 - CMD-01, CMD-04`() {
        val athlete = testAthlete()

        service.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(ltHr = BigDecimal(160), ltPace = BigDecimal(285)))

        val profile = profiles.load(athlete)
        assertEquals(LtUpdated(160, 285, maxHr = null, estimated = false), profile.lt)
        assertEquals(174, profile.zones?.maxHr)
        assertEquals(HrRange(161, 174), profile.zones?.garminZones?.last()?.hr)
    }

    @Test
    fun `VIEW-01 shows the default max HR as default`() {
        setLtHrAndLtPace("""{"ltHr":160,"ltPace":285}""").andExpect { status { isNoContent() } }

        val default = AthleteZones.defaultMaxHr(predefined.age(LocalDate.now()))
        mockMvc.get(API) { with(athlete()) }.andExpect {
            jsonPath("$.maxHr") { value(default) }
            jsonPath("$.maxHrDefault") { value(true) }
            jsonPath("$.garminZones[4].hr.to") { value(default) }
        }
    }

    // CMD-01 og resolved question 1: kender atleten ikke sin LT, sætter systemet LT HR til 89 % af max HR og LT pace
    // til 6:00; værdierne vises som estimerede.
    @Test
    fun `When the athlete does not know LT, LT HR is 89 percent of the default max HR and LT pace 6-00 - CMD-01 records an estimated EVT-02`() {
        val athlete = testAthlete()

        service.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(ltUnknown = true))

        val profile = profiles.load(athlete)
        assertEquals(LtUpdated(ltHr = 155, ltPace = 360, maxHr = null, estimated = true), profile.lt)
        assertEquals(Triple(155, 360, 174), profile.zones?.let { Triple(it.ltHr, it.ltPace, it.maxHr) })
    }

    @Test
    fun `When the athlete does not know LT but knows max HR, LT HR is 89 percent of max HR - CMD-01`() {
        val before = version(predefined)

        setLtHrAndLtPace("""{"ltUnknown":true,"maxHr":189}""").andExpect { status { isNoContent() } }

        assertEquals(json("""{"ltHr":168,"ltPace":360,"maxHr":189,"estimated":true}"""), eventsAfter(predefined, before).first().second)
        mockMvc.get(API) { with(athlete()) }.andExpect {
            jsonPath("$.ltHr") { value(168) }
            jsonPath("$.ltPace") { value(360) }
            jsonPath("$.ltEstimated") { value(true) }
        }
    }

    // Regel B7 (HR er et helt tal over 0), B9 og reglerne for zonerne: CMD-01 afvises med en begrundelse, og
    // intet gemmes.
    @Test
    fun `CMD-01 is rejected with a reason when LT HR, LT pace or max HR break the rules - no EVT-02`() {
        val default = AthleteZones.defaultMaxHr(predefined.age(LocalDate.now()))
        val rejected = listOf(
            """{"ltPace":269}""" to "LT HR must be a whole number greater than 0.",
            """{"ltHr":0,"ltPace":269}""" to "LT HR must be a whole number greater than 0.",
            """{"ltHr":-169,"ltPace":269}""" to "LT HR must be a whole number greater than 0.",
            """{"ltHr":169.5,"ltPace":269}""" to "LT HR must be a whole number greater than 0.",
            """{"ltHr":169}""" to "LT pace must be a whole number of seconds per km greater than 0.",
            """{"ltHr":169,"ltPace":0}""" to "LT pace must be a whole number of seconds per km greater than 0.",
            """{"ltHr":169,"ltPace":269.5}""" to "LT pace must be a whole number of seconds per km greater than 0.",
            """{"ltHr":169,"ltPace":269,"maxHr":0}""" to "Max HR must be a whole number greater than 0.",
            """{"ltHr":169,"ltPace":269,"maxHr":188.5}""" to "Max HR must be a whole number greater than 0.",
            """{"ltHr":169,"ltPace":269,"maxHr":169}""" to
                "Max HR must be higher than LT HR, because Garmin zone Z5 goes from LT HR up to max HR.",
            """{"ltHr":$default,"ltPace":269}""" to
                "LT HR must be lower than the default max HR of $default (208 − 0.7 × age), because Garmin zone Z5 goes from LT HR up to max HR. Enter your max HR.",
            """{"ltHr":93,"ltPace":269,"maxHr":189}""" to "LT HR is too low to give zones of whole beats without gaps or overlaps.",
            """{"ltHr":169,"ltPace":15,"maxHr":189}""" to "LT pace must be slower than 0:15 per km, because Over LT2 is LT pace − 0:15/km.",
        )
        val before = version(predefined)

        for ((body, reason) in rejected) {
            setLtHrAndLtPace(body).andExpect {
                status { isBadRequest() }
                jsonPath("$.detail") { value(reason) }
            }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    @Test
    fun `CMD-02 is rejected with a reason when the weekly distance is missing or negative - no EVT-03`() {
        val before = version(predefined)

        for (body in listOf("""{}""", """{"weeklyDistance":-1}""")) {
            setCurrentWeeklyDistance(body).andExpect {
                status { isBadRequest() }
                jsonPath("$.detail") { value("Weekly distance must be a number of km, 0 or more.") }
            }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    // Regel B11: det sekundære pas er et morgenløb i restitutionszonen, højst ét pr. dag.
    @Test
    fun `A day has a primary session with a training focus and at most one secondary session - CMD-03 records EVT-04`() {
        val athlete = testAthlete()

        service.setAvailableDays(
            athlete,
            SetAvailableDays(
                listOf(
                    AvailableDayInput(DayOfWeek.MONDAY, TrainingFocus.RECOVERY, secondarySession = false),
                    AvailableDayInput(DayOfWeek.TUESDAY, TrainingFocus.SPEED, secondarySession = true),
                    AvailableDayInput(DayOfWeek.THURSDAY, TrainingFocus.THRESHOLD_TEMPO, secondarySession = true),
                ),
            ),
        )

        assertEquals(
            listOf(
                AvailableDay(DayOfWeek.MONDAY, TrainingFocus.RECOVERY, secondarySession = false),
                AvailableDay(DayOfWeek.TUESDAY, TrainingFocus.SPEED, secondarySession = true),
                AvailableDay(DayOfWeek.THURSDAY, TrainingFocus.THRESHOLD_TEMPO, secondarySession = true),
            ),
            profiles.load(athlete).availableDays,
        )
    }

    // Resolved question 6: "CMD-03 rejects Speed and Threshold/tempo on consecutive days and explains why."
    @Test
    fun `Speed and Threshold-tempo on consecutive days are rejected with an explanation - no EVT-04`() {
        val before = version(predefined)
        val why = "Speed and Threshold/tempo are quality workouts, and two quality workouts are never on consecutive days."

        setAvailableDays("""{"days":[{"day":"TUESDAY","focus":"SPEED"},{"day":"WEDNESDAY","focus":"THRESHOLD_TEMPO"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Speed on Tuesday and Threshold/tempo on Wednesday are on consecutive days. $why") }
        }
        setAvailableDays("""{"days":[{"day":"THURSDAY","focus":"THRESHOLD_TEMPO"},{"day":"FRIDAY","focus":"THRESHOLD_TEMPO"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Threshold/tempo on Thursday and Threshold/tempo on Friday are on consecutive days. $why") }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    // Regel B11: "Sunday and the following Monday count as consecutive days."
    @Test
    fun `Sunday and the following Monday count as consecutive days - no EVT-04`() {
        val before = version(predefined)

        setAvailableDays("""{"days":[{"day":"MONDAY","focus":"SPEED"},{"day":"SUNDAY","focus":"THRESHOLD_TEMPO"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") {
                value(
                    "Threshold/tempo on Sunday and Speed on Monday are on consecutive days. Speed and Threshold/tempo are quality workouts, " +
                        "and two quality workouts are never on consecutive days. Sunday and the following Monday count as consecutive days.",
                )
            }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    @Test
    fun `Quality days with a day in between are accepted - CMD-03 records EVT-04`() {
        val before = version(predefined)

        setAvailableDays(
            """{"days":[{"day":"TUESDAY","focus":"SPEED"},{"day":"WEDNESDAY","focus":"EASY_RUN"},{"day":"THURSDAY","focus":"THRESHOLD_TEMPO"},
               {"day":"SATURDAY","focus":"SPEED"},{"day":"SUNDAY","focus":"LONG_RUN"},{"day":"MONDAY","focus":"RECOVERY","secondarySession":true}]}""",
        ).andExpect { status { isNoContent() } }

        assertEquals(listOf(AvailableDaysSet.TYPE), eventsAfter(predefined, before).map { it.first })
    }

    @Test
    fun `CMD-03 is rejected when a day has no training focus or is listed twice - no EVT-04`() {
        val before = version(predefined)

        setAvailableDays("""{"days":[{"day":"TUESDAY","secondarySession":true}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Tuesday must have a training focus.") }
        }
        setAvailableDays("""{"days":[{"day":"TUESDAY","focus":"SPEED"},{"day":"TUESDAY","focus":"EASY_RUN"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("Tuesday is listed more than once. A day has one primary session and at most one secondary session.") }
        }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    // Regel B10: "LT is never revised from threshold workouts." At gennemføre et threshold-pas (Feature-004) gemmer
    // intet Event i atletens running profile.
    @Test
    fun `Completing a threshold workout does not change LT - no EVT-02`() {
        val plan = trainingPlanImport.seedTrainingPlan().copy(id = TestTrainingPlans.uniqueId("5k-2026")).also { trainingPlans.record(it) }
        val threshold = plan.workouts.first { it.type == WorkoutType.THRESHOLD }
        val before = version(predefined)

        mockMvc.post("/api/training-plans/${plan.id}/workouts/${threshold.id}/mark-workout-completed") {
            with(athlete())
            with(csrfToken())
        }.andExpect { status { isNoContent() } }
        mockMvc.post("/api/training-plans/${plan.id}/workouts/${threshold.id}/set-completed-activity-details") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = """{"duration":2700,"distance":9.5}"""
        }.andExpect { status { isNoContent() } }

        assertEquals(emptyList(), eventsAfter(predefined, before))
    }

    @Test
    fun `The running profile requires login, and commands require the CSRF token`() {
        mockMvc.get(API).andExpect { status { isUnauthorized() } }
        mockMvc.post("$API/set-current-weekly-distance") {
            with(athlete())
            contentType = MediaType.APPLICATION_JSON
            content = """{"weeklyDistance":25}"""
        }.andExpect { status { isForbidden() } }
    }

    // Regel (VIEW-01): "The running profile is the tab "Profile" in the bottom menu. The UI is in English."
    @Test
    fun `The running profile is the tab Profile in the bottom menu - VIEW-01`() {
        mockMvc.get("/index.html") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("""<button class="tab" id="tab-profile" onclick="go('#/profile')">Profile</button>""")) }
        }
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("Athlete running profile")) }
        }
    }

    private fun setLtHrAndLtPace(body: String) = command("set-lt-hr-and-lt-pace", body)

    private fun setCurrentWeeklyDistance(body: String) = command("set-current-weekly-distance", body)

    private fun setAvailableDays(body: String) = command("set-available-days", body)

    private fun command(name: String, body: String) =
        mockMvc.post("$API/$name") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun version(athlete: Athlete): Long = eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).lastOrNull()?.version ?: 0L

    private fun eventsAfter(athlete: Athlete, version: Long): List<Pair<String, JsonNode>> =
        eventStore.readStream(AthleteRunningProfiles.streamId(athlete)).filter { it.version > version }.map { it.type to jsonMapper.readTree(it.data) }

    private fun json(json: String): JsonNode = jsonMapper.readTree(json)

    private companion object {
        const val API = "/api/athlete-running-profile"
    }
}
