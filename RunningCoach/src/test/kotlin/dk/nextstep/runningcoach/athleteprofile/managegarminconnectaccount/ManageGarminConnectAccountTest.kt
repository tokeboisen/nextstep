package dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.garminconnect.FakeGarminConnect
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * Feature-008 "Manage Garmin Connect Account": US-01 CMD-02 "Set Garmin Connect API key" → EVT-02, SVC-02 "Garmin Connect
 * Service" → CMD-01 "Get userprofile/settings" → EXT-01 → EVT-01 or EVT-03, SVC-03 → CMD-03 "Update Athlete settings" →
 * EVT-04, the rules in section 7 and VIEW-01 "Athlete Settings". US-01 has no Gherkin scenarios; the tests follow the rules.
 *
 * Garmin is the fake Garmin ([FakeGarminConnect]), where each key has its own account. Most tests use their own athletes
 * with their own streams; the web API belongs to the predefined athlete.
 */
class ManageGarminConnectAccountTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var jdbcClient: JdbcClient

    @Autowired
    private lateinit var service: ManageGarminConnectAccountService

    @Autowired
    private lateinit var settings: AthleteSettingsStore

    @Autowired
    private lateinit var accounts: GarminConnectAccounts

    @Autowired
    private lateinit var apiKeys: GarminApiKeys

    @Autowired
    private lateinit var views: AthleteSettingsViews

    private fun testAthlete() = Athlete("test-${UUID.randomUUID()}@example.com", "Test", "Male", LocalDate.of(1978, 3, 23))

    // Rule (CMD-02, SVC-02, EVT-01, SVC-03, CMD-03, EVT-04): the key is only used once Garmin has accepted it.
    @Test
    fun `The athlete sets a key Garmin accepts - CMD-02 records EVT-02, SVC-02 CMD-01 records EVT-01 and SVC-03 CMD-03 records EVT-04`() {
        val athlete = testAthlete()
        val key = FakeGarminConnect.newKey()

        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(key, "2027-01-30"), TODAY)

        val events = events(athlete)
        assertEquals(
            listOf(GarminConnectApiKeyUpdated.TYPE, GarminConnected.TYPE, GarminConnectAccountConnected.TYPE),
            events.map { it.first },
        )
        val keyId = events[0].second["key"].asString()
        assertEquals("2027-01-30", events[0].second["expiry"].asString())
        assertEquals(keyId, events[1].second["key"].asString())
        assertEquals(keyId, events[2].second["key"].asString())
        assertEquals("2027-01-30", events[2].second["expiry"].asString())
        assertNotNull(events[2].second["connected"].asString())
        // CMD-01 "Get userprofile/settings" has been called in EXT-01 with the key.
        assertTrue(FakeGarminConnect.requestsWith("ApiKey $key").isNotEmpty())
        // VIEW-01 shows the connection, and Feature-004 can now use the key.
        val view = views.view(athlete, TODAY).garminConnect
        assertTrue(view.connected)
        assertEquals(LocalDate.of(2027, 1, 30), view.expiry)
        assertNull(view.failure)
        assertEquals(key, accounts.connectedKey(athlete, TODAY)?.value)
    }

    // Rule (CMD-02, SVC-02, EVT-03): "If Garmin rejects it (EVT-03), the key is discarded, and VIEW-01 shows why."
    @Test
    fun `Garmin rejects the key - SVC-02 records EVT-03, the key is discarded and VIEW-01 shows why`() {
        val athlete = testAthlete()

        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(FakeGarminConnect.unknownKey(), "2027-01-30"), TODAY)

        val events = events(athlete)
        assertEquals(listOf(GarminConnectApiKeyUpdated.TYPE, GarminConnectionFailed.TYPE), events.map { it.first })
        assertEquals(events[0].second["key"].asString(), events[1].second["key"].asString())
        assertEquals(0, storedKeys(athlete))
        val view = views.view(athlete, TODAY).garminConnect
        assertFalse(view.connected)
        assertEquals(events[1].second["reason"].asString(), view.failure)
        assertTrue(view.failure!!.startsWith("Garmin Connect rejected the key."))
        assertNull(accounts.connectedKey(athlete, TODAY))
    }

    @Test
    fun `Garmin Connect cannot be reached - SVC-02 records EVT-03 and the key is discarded`() {
        val athlete = testAthlete()
        val key = FakeGarminConnect.newKey()
        FakeGarminConnect.account(key).unavailable = true

        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(key, "2027-01-30"), TODAY)

        assertEquals(listOf(GarminConnectApiKeyUpdated.TYPE, GarminConnectionFailed.TYPE), events(athlete).map { it.first })
        assertEquals(0, storedKeys(athlete))
        assertTrue(views.view(athlete, TODAY).garminConnect.failure!!.startsWith("Garmin Connect could not be reached"))
    }

    // Rule (CMD-02): "The key is stored encrypted and is never shown again." The key is not in the events either.
    @Test
    fun `The key is stored encrypted and is never shown again - not in the events, the table or VIEW-01`() {
        val key = FakeGarminConnect.newKey()

        setGarminConnectApiKey("""{"apiKey":"$key","expiry":"2027-01-30"}""").andExpect { status { isNoContent() } }

        val athlete = Athletes.PREDEFINED
        val stream = eventStore.readStream(AthleteSettingsStore.streamId(athlete))
        assertTrue(stream.none { it.data.contains(key) })
        val connected = checkNotNull(settings.load(athlete).garminConnect)
        val encrypted = jdbcClient.sql("SELECT encrypted FROM garmin_connect_keys WHERE id = :id").param("id", connected.key)
            .query(ByteArray::class.java).single()
        assertFalse(String(encrypted, StandardCharsets.ISO_8859_1).contains(key))
        assertEquals(key, apiKeys.load(athlete, connected.key)?.value)
        mockMvc.get("/api/athlete-settings?date=$TODAY") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.garminConnect.connected") { value(true) }
            jsonPath("$.garminConnect.expiry") { value("2027-01-30") }
            content { string(org.hamcrest.Matchers.not(containsString(key))) }
        }
    }

    // Input validation of CMD-02: the key and the expiry date must be present, and the expiry date must not have passed.
    @Test
    fun `CMD-02 needs a key and an expiry date that has not passed - 400 and no EVT-02`() {
        val before = eventStore.readStream(AthleteSettingsStore.streamId(Athletes.PREDEFINED)).size
        val key = FakeGarminConnect.newKey()

        for (body in listOf(
            """{"expiry":"2027-01-30"}""",
            """{"apiKey":"  ","expiry":"2027-01-30"}""",
            """{"apiKey":"abc def","expiry":"2027-01-30"}""",
            """{"apiKey":"$key"}""",
            """{"apiKey":"$key","expiry":"30-01-2027"}""",
        )) {
            setGarminConnectApiKey(body).andExpect { status { isBadRequest() } }
        }
        setGarminConnectApiKey("""{"apiKey":"$key","expiry":"2026-11-09"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value("The expiry date, Monday 9 November 2026, has passed. Create a new key on Garmin Connect.") }
        }

        assertEquals(before, eventStore.readStream(AthleteSettingsStore.streamId(Athletes.PREDEFINED)).size)
        assertTrue(FakeGarminConnect.requestsWith("ApiKey $key").isEmpty())
    }

    // Rule (AGG-03): the new key replaces the connected one, which is no longer used and is therefore discarded.
    @Test
    fun `A new key Garmin accepts replaces the connected key - EVT-04 and the old key is discarded`() {
        val athlete = testAthlete()
        val first = FakeGarminConnect.newKey()
        val second = FakeGarminConnect.newKey()
        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(first, "2027-01-30"), TODAY)

        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(second, "2027-11-10"), TODAY)

        assertEquals(second, accounts.connectedKey(athlete, TODAY)?.value)
        assertEquals(1, storedKeys(athlete))
        assertEquals(LocalDate.of(2027, 11, 10), views.view(athlete, TODAY).garminConnect.expiry)
    }

    // Rule (CMD-02, EVT-03): only the rejected key is discarded; the connected one is still used.
    @Test
    fun `A new key Garmin rejects keeps the connected key - EVT-03, and VIEW-01 shows both`() {
        val athlete = testAthlete()
        val first = FakeGarminConnect.newKey()
        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(first, "2027-01-30"), TODAY)

        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(FakeGarminConnect.unknownKey(), "2027-11-10"), TODAY)

        assertEquals(first, accounts.connectedKey(athlete, TODAY)?.value)
        assertEquals(1, storedKeys(athlete))
        val view = views.view(athlete, TODAY).garminConnect
        assertTrue(view.connected)
        assertEquals(LocalDate.of(2027, 1, 30), view.expiry)
        assertNotNull(view.failure)
    }

    // Rule (CMD-02, AGG-03): the athlete enters the expiry date, and an expired key is not used (Feature-004: "Connect Garmin again").
    @Test
    fun `A key past its expiry date is not used - VIEW-01 shows it expired`() {
        val athlete = testAthlete()
        service.setGarminConnectApiKey(athlete, SetGarminConnectApiKey(FakeGarminConnect.newKey(), "2026-11-12"), TODAY)

        assertNotNull(accounts.connectedKey(athlete, LocalDate.of(2026, 11, 12)))
        assertNull(accounts.connectedKey(athlete, LocalDate.of(2026, 11, 13)))
        assertTrue(views.view(athlete, LocalDate.of(2026, 11, 13)).garminConnect.expired)
        assertFalse(views.view(athlete, LocalDate.of(2026, 11, 12)).garminConnect.expired)
    }

    // VIEW-01 "Athlete Settings" via the web API: CMD-02 responds 204, and VIEW-01 shows why Garmin rejected the key.
    @Test
    fun `VIEW-01 shows why Garmin rejected the key - CMD-02 answers 204 after EVT-03`() {
        setGarminConnectApiKey("""{"apiKey":"${FakeGarminConnect.unknownKey()}","expiry":"2027-01-30"}""").andExpect { status { isNoContent() } }

        mockMvc.get("/api/athlete-settings?date=$TODAY") { with(athlete()) }.andExpect {
            status { isOk() }
            jsonPath("$.garminConnect.failure") { value(containsString("Garmin Connect rejected the key.")) }
            jsonPath("$.garminConnect.checking") { value(false) }
        }
    }

    private fun setGarminConnectApiKey(json: String) =
        mockMvc.post("/api/athlete-settings/set-garmin-connect-api-key?date=$TODAY") {
            with(athlete())
            with(csrfToken())
            contentType = MediaType.APPLICATION_JSON
            content = json
        }

    private fun events(athlete: Athlete): List<Pair<String, JsonNode>> =
        eventStore.readStream(AthleteSettingsStore.streamId(athlete)).map { it.type to jsonMapper.readTree(it.data) }

    private fun storedKeys(athlete: Athlete): Int =
        jdbcClient.sql("SELECT count(*) FROM garmin_connect_keys WHERE username = :username").param("username", athlete.username)
            .query(Int::class.javaObjectType).single()

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 11, 10)
    }
}
