package dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.usermanagement.CreateUser
import dk.nextstep.runningcoach.usermanagement.CreateUserFailed
import dk.nextstep.runningcoach.usermanagement.CreateUserService
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/** Feature-016 "Manage health data consent" and its effect on the other features. */
class HealthDataConsentTest : IntegrationTest() {

    @Autowired private lateinit var consents: HealthDataConsents
    @Autowired private lateinit var createUserService: CreateUserService

    @Test
    fun `The consent is optional when the user is created, and AI feedback requires it`() {
        val with = "with-${UUID.randomUUID().toString().take(8)}@example.com"
        val without = "without-${UUID.randomUUID().toString().take(8)}@example.com"
        createUserService.createUser(CreateUser(with, "a password 123", "With Consent", "Other", "1990-01-01", healthDataConsent = "yes"))
        createUserService.createUser(CreateUser(without, "a password 123", "Without Consent", "Other", "1990-01-01"))

        assertTrue(consents.consent(with).consent)
        assertFalse(consents.consent(without).consent)
        val e = assertFailsWith<CreateUserFailed> {
            createUserService.createUser(CreateUser("ai-${UUID.randomUUID().toString().take(8)}@example.com", "a password 123", "AI Only", "Other", "1990-01-01", aiCoachFeedback = "yes"))
        }
        assertEquals(listOf("Coach feedback with AI requires consent to health data."), e.reasons)
    }

    // Scenarios: The athlete withdraws the consent; The athlete gives the consent again
    @Test
    fun `The athlete withdraws the consent and gives it again - the health features are paused in between`() {
        setConsent(false)
        mockMvc.get("/api/health-data-consent") { with(athlete()) }.andExpect { jsonPath("$.consent") { value(false) } }
        mockMvc.post("/api/athlete-running-profile/set-lt-hr-and-lt-pace") {
            with(athlete()); with(csrfToken()); contentType = MediaType.APPLICATION_JSON; content = """{"ltHr":169,"ltPace":269,"maxHr":189}"""
        }.andExpect { status { isConflict() }; jsonPath("$.code") { value("HEALTH_DATA_CONSENT_REQUIRED") }; jsonPath("$.detail") { value("Give consent to health data under Athlete Settings.") } }
        mockMvc.get("/api/athlete-running-profile") { with(athlete()) }.andExpect { jsonPath("$.healthDataPaused") { value(true) }; jsonPath("$.ltHr") { doesNotExist() } }

        setConsent(true)
        mockMvc.get("/api/athlete-running-profile") { with(athlete()) }.andExpect { jsonPath("$.healthDataPaused") { value(false) }; jsonPath("$.ltHr") { isNumber() } }
    }

    private fun setConsent(consent: Boolean) {
        mockMvc.post("/api/health-data-consent") {
            with(athlete()); with(csrfToken()); contentType = MediaType.APPLICATION_JSON; content = """{"consent":$consent}"""
        }.andExpect { status { isNoContent() } }
    }
}
