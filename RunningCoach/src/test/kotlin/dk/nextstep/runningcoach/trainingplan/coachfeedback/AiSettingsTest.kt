package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/** Feature-017 "Set AI API key". */
class AiSettingsTest : IntegrationTest() {

    @Autowired private lateinit var store: AiApiKeyStore
    @Autowired private lateinit var eventStore: EventStore

    private fun admin() = user(StaticLoginConfig.USERNAME).roles(StaticLoginConfig.ADMIN)

    // Scenario: The admin sets the AI API key
    @Test
    fun `The admin sets the AI API key - EVT-01 is recorded without the key, and the key is used`() {
        mockMvc.post("/api/coach/admin/ai-settings") {
            with(admin()); with(csrfToken()); contentType = MediaType.APPLICATION_JSON; content = """{"aiApiKey":"sk-test-secret-key"}"""
        }.andExpect { status { isNoContent() } }

        mockMvc.get("/api/coach/admin/ai-settings") { with(admin()) }.andExpect {
            status { isOk() }; jsonPath("$.keySet") { value(true) }; jsonPath("$.aiApiKey") { doesNotExist() }
        }
        assertEquals("sk-test-secret-key", store.key())
        val events = eventStore.readStream("ai-settings:nextstep")
        assertEquals(AiApiKeySet.TYPE, events.last().type)
        assertFalse(events.any { it.data.contains("sk-test-secret-key") })
    }

    // Scenario: Only the admin can set the key
    @Test
    fun `Only the admin can set the key - an athlete gets 403`() {
        mockMvc.post("/api/coach/admin/ai-settings") {
            with(athlete()); with(csrfToken()); contentType = MediaType.APPLICATION_JSON; content = """{"aiApiKey":"sk-not-allowed"}"""
        }.andExpect { status { isForbidden() } }
        mockMvc.get("/api/coach/admin/ai-settings") { with(athlete()) }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `A key with spaces is rejected with the reason`() {
        mockMvc.post("/api/coach/admin/ai-settings") {
            with(admin()); with(csrfToken()); contentType = MediaType.APPLICATION_JSON; content = """{"aiApiKey":"sk with spaces"}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.detail") { value("The key can only contain letters, digits and symbols, without spaces. Copy the key again.") } }
    }
}
