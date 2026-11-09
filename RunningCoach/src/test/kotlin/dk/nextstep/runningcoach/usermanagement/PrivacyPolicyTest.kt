package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.IntegrationTest
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

/** Feature-013 "Read privacy policy": VIEW-01 "Privacy policy" and the links from New user (Feature-001) and Profile (Feature-002). */
class PrivacyPolicyTest : IntegrationTest() {

    // Scenario: The user reads the privacy policy before creating a user
    @Test
    fun `The user reads the privacy policy before creating a user - New user links to VIEW-01, which needs no login`() {
        mockMvc.get("/new-user").andExpect {
            status { isOk() }
            content { string(containsString("<a href=\"/privacy\">Privacy policy</a>")) }
        }
        mockMvc.get("/privacy").andExpect {
            status { isOk() }
            content { string(containsString("<h1>Privacy policy</h1>")) }
            content { string(containsString("article 9(2)(a)")) }
            // The page loads nothing from third parties.
            content { string(not(containsString("fonts.googleapis.com\" rel=\"stylesheet"))) }
            content { string(not(containsString("<link href=\"https://fonts.googleapis.com"))) }
        }
    }

    // Scenario: The athlete reads the privacy policy from Profile
    @Test
    fun `The athlete reads the privacy policy from Profile - the tab has the link at the bottom`() {
        mockMvc.get("/app.js") { with(athlete()) }.andExpect {
            status { isOk() }
            content { string(containsString("<a href=\"/privacy\">Privacy policy</a>")) }
        }
    }
}
