package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig.Companion.REMEMBER_ME_COOKIE
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * Feature-010 "Reset password": VIEW-01 "Users" (Admin) → CMD-01 "Reset password" → AGG-01 User → EVT-01 "Password reset"
 * or EVT-02 "Reset password failed". The scenarios in section 6 and the rules in section 7. The admin logs in as the
 * predefined user (resolved question "Who is the admin").
 */
class ResetPasswordTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var createUserService: CreateUserService

    private val username = "reset-${UUID.randomUUID().toString().take(8)}@example.com"
    private val oldPassword = "old password 123"
    private val newPassword = "new password 456"

    // Scenario: The admin resets a user's password
    @Test
    fun `The admin resets a user's password - CMD-01 records EVT-02, and only the new password works`() {
        // Given the user exists
        createUser()
        val rememberMe = checkNotNull(login(username, oldPassword).andExpect { match(authenticated()) }.andReturn().response.getCookie(REMEMBER_ME_COOKIE))

        // When the Admin performs CMD-01 "Reset password" with a new password of 12 characters
        resetPassword(adminSession(), username, newPassword).andExpect {
            status { isSeeOther() }
            header { string("Location", "/admin/users?reset=" + username.replace("@", "%40")) }
        }

        // Then EVT-01 "Password reset" is recorded
        val events = eventStore.readStream(Users.userStream(username))
        assertEquals(listOf(UserCreated.TYPE, PasswordReset.TYPE), events.map { it.type })
        assertFalse(events.last().data.contains(newPassword))
        // And the user logs in with the new password and not with the old one
        login(username, newPassword).andExpect { match(authenticated().withUsername(username)) }
        login(username, oldPassword).andExpect { redirectedUrl("/login?error") }
        // The remember-me cookie from before the reset is no longer valid.
        mockMvc.get("/api/training-plan") { cookie(rememberMe) }.andExpect { status { isUnauthorized() } }
    }

    // Scenario: Reset password fails when the new password is too short
    @Test
    fun `Reset password fails when the new password is too short - EVT-02, and the password is not changed`() {
        createUser()

        resetPassword(adminSession(), username, "a".repeat(11)).andExpect {
            status { isBadRequest() }
            content { string(containsString("The password could not be reset.")) }
            content { string(containsString("The password must be 12 to 128 characters.")) }
        }

        assertEquals(1, eventStore.readStream(Users.userStream(username)).size)
        login(username, oldPassword).andExpect { match(authenticated()) }
    }

    // Rule: the user must be a created user; the predefined user's password cannot be reset here.
    @Test
    fun `Reset password fails for an unknown user and for the predefined user - EVT-02`() {
        val admin = adminSession()
        resetPassword(admin, "nobody-${UUID.randomUUID()}@example.com", newPassword).andExpect {
            status { isBadRequest() }
            content { string(containsString("The user does not exist.")) }
        }
        resetPassword(admin, StaticLoginConfig.USERNAME, newPassword).andExpect {
            status { isBadRequest() }
            content { string(containsString("The predefined user&#39;s password is set outside the app")) }
        }
    }

    // Scenario: A user who is not the admin cannot reset passwords
    @Test
    fun `A user who is not the admin cannot open VIEW-01 or perform CMD-01`() {
        // Given the logged-in user is a created user
        createUser()
        val session = login(username, oldPassword).andReturn().request.session as MockHttpSession

        // When the user opens VIEW-01 "Users", then access is denied
        mockMvc.get("/admin/users") { this.session = session }.andExpect { status { isForbidden() } }
        resetPassword(session, username, newPassword).andExpect { status { isForbidden() } }
        // Without login the user is sent to the login page.
        mockMvc.get("/admin/users").andExpect { status { is3xxRedirection() } }
        assertEquals(1, eventStore.readStream(Users.userStream(username)).size)
    }

    // VIEW-01 "Users" lists the created users.
    @Test
    fun `VIEW-01 Users lists the created users with username and name`() {
        createUser()

        mockMvc.get("/admin/users") { session = adminSession() }.andExpect {
            status { isOk() }
            content { string(containsString("<h1>Users</h1>")) }
            content { string(containsString("<b>$username</b> – Reset Runner")) }
            content { string(containsString("<option value=\"$username\">")) }
        }
    }

    // Scenario: Only the admin sees the link to Users (the tab "Profile" shows it when admin is true).
    @Test
    fun `Only the admin sees the link to Users - GET api current-user`() {
        createUser()
        mockMvc.get("/api/current-user") { session = adminSession() }.andExpect {
            status { isOk() }
            jsonPath("$.username") { value(StaticLoginConfig.USERNAME) }
            jsonPath("$.admin") { value(true) }
        }
        val session = login(username, oldPassword).andReturn().request.session as MockHttpSession
        mockMvc.get("/api/current-user") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$.username") { value(username) }
            jsonPath("$.admin") { value(false) }
        }
    }

    private fun createUser() {
        createUserService.createUser(CreateUser(username, oldPassword, "Reset Runner", "Other", "1988-08-08"))
    }

    /** Logs in as the predefined user (the admin) on the login page and returns the session. */
    private fun adminSession(): MockHttpSession =
        login(StaticLoginConfig.USERNAME, password).andExpect { match(authenticated().withRoles(StaticLoginConfig.ADMIN)) }
            .andReturn().request.session as MockHttpSession

    private fun login(username: String, password: String): ResultActionsDsl =
        mockMvc.post("/login") {
            with(csrfToken())
            param("username", username)
            param("password", password)
        }

    private fun resetPassword(session: MockHttpSession, username: String, newPassword: String): ResultActionsDsl =
        mockMvc.post("/admin/users/reset-password") {
            this.session = session
            with(csrfToken())
            param("username", username)
            param("newPassword", newPassword)
        }
}
