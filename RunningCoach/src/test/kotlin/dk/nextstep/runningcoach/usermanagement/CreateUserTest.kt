package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig.Companion.REMEMBER_ME_COOKIE
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * Feature-001 "Create new athlete": VIEW-01 "New user" → CMD-02 "Create user" → AGG-02 User → EVT-02 "User created" or
 * EVT-03 "Create user failed", and SVC-01 "Create athlete" → CMD-01 → AGG-01 Athlete → EVT-01 "Athlete created". The
 * scenarios in sections 6 and 7 and the rules in section 7.
 */
class CreateUserTest : IntegrationTest() {

    @Autowired
    private lateinit var eventStore: EventStore

    @Autowired
    private lateinit var athletes: Athletes

    @Autowired
    private lateinit var users: Users

    /** A username no other test uses. */
    private val username = "runner-${UUID.randomUUID().toString().take(8)}@example.com"

    private val password = "correct horse battery"

    // User story US-01, Scenario: A user is created
    @Test
    fun `A user is created - CMD-02 records EVT-02 with the password only as a hash, and the user is sent to the login page`() {
        // Given no athlete exists
        assertNull(athletes.find(username))

        // When the user performs CMD-02 "Create user" with Username and Password
        createUser(username, password).andExpect {
            status { isSeeOther() }
            header { string("Location", "/login?created") }
        }

        // Then EVT-02 "User created" is recorded
        val events = eventStore.readStream(Users.userStream(username))
        assertEquals(listOf(UserCreated.TYPE), events.map { it.type })
        assertFalse(events.single().data.contains(password))
        val user = checkNotNull(users.user(username))
        assertTrue(user.passwordHash.startsWith("\$2"))
        mockMvc.get("/login?created").andExpect { content { string(containsString("Your user has been created. Log in.")) } }
    }

    // Feature-014 "Create athlete", Scenario: The athlete is created for the new user
    @Test
    fun `The athlete is created for the new user - SVC-01 performs CMD-01 and records EVT-02`() {
        // Given EVT-01 "User created" has been recorded (Feature-001 EVT-02)
        createUser(username, password, name = "New Runner", gender = "Female", birthdate = "1990-05-17")

        // Then CMD-01 "Create athlete" is performed, and EVT-02 "Athlete created" is recorded
        assertEquals(listOf(AthleteCreated.TYPE), eventStore.readStream(Users.athleteStream(username)).map { it.type })
        assertEquals(Athlete(username, "New Runner", "Female", LocalDate.of(1990, 5, 17)), athletes.find(username))
    }

    // Rule: "The athlete stays logged in with a cookie." The new user logs in like the predefined user.
    @Test
    fun `The new user logs in, stays logged in with a cookie and has its own empty profile`() {
        createUser(username, password)

        val login = mockMvc.post("/login") {
            with(csrfToken())
            param("username", username.uppercase())
            param("password", password)
        }.andExpect {
            match(authenticated().withUsername(username))
            redirectedUrl("/")
            cookie { exists(REMEMBER_ME_COOKIE) }
        }.andReturn()
        val rememberMe = checkNotNull(login.response.getCookie(REMEMBER_ME_COOKIE))

        // The athlete has no running profile, goal or training plan yet (Feature-002, Feature-006).
        mockMvc.get("/api/training-plan") { cookie(rememberMe) }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/training-plan/missing") { cookie(rememberMe) }.andExpect {
            content { string(containsString("LT HR and LT pace")) }
        }
        mockMvc.post("/login") {
            with(csrfToken())
            param("username", username)
            param("password", "not-$password")
        }.andExpect { redirectedUrl("/login?error") }
    }

    // Scenario: Create user fails when the username is taken
    @Test
    fun `Create user fails when the username is taken - EVT-03, regardless of upper and lower case, also for the predefined user`() {
        createUser(username, password)

        createUser(username.uppercase(), "another password 123").andExpect {
            status { isBadRequest() }
            content { string(containsString("The user could not be created.")) }
            content { string(containsString("The username is taken.")) }
        }
        createUser(StaticLoginConfig.USERNAME, password).andExpect {
            status { isBadRequest() }
            content { string(containsString("The username is taken.")) }
        }
        // And no user is created
        assertEquals(1, eventStore.readStream(Users.userStream(username)).size)
    }

    // Scenario: Create user fails when the password is too short
    @Test
    fun `Create user fails when the password is too short - EVT-03, and the form keeps what was entered except the password`() {
        createUser(username, "a".repeat(11), name = "Short Password").andExpect {
            status { isBadRequest() }
            content { string(containsString("The password must be 12 to 128 characters.")) }
            content { string(containsString("value=\"$username\"")) }
            content { string(containsString("value=\"Short Password\"")) }
            content { string(not(containsString("a".repeat(11)))) }
        }
        // And no user is created
        assertTrue(eventStore.readStream(Users.userStream(username)).isEmpty())
        assertNull(athletes.find(username))
    }

    // Rule: username is an email address, name is required, gender is Male, Female or Other, birthdate is before today.
    @Test
    fun `Create user fails with every invalid field - EVT-03 has all the reasons`() {
        createUser("not-an-email", "x".repeat(129), name = " ", gender = "Unknown", birthdate = LocalDate.now().toString()).andExpect {
            status { isBadRequest() }
            content { string(containsString("Enter a valid email address as username.")) }
            content { string(containsString("The password must be 12 to 128 characters.")) }
            content { string(containsString("Enter your name.")) }
            content { string(containsString("Choose a gender: Male, Female, Other.")) }
            content { string(containsString("Enter a birthdate before today.")) }
        }
    }

    // VIEW-01 needs no login, and creating a user needs the CSRF token like every other form.
    @Test
    fun `VIEW-01 New user is open without login, and CMD-02 without a CSRF token is rejected`() {
        mockMvc.get("/new-user").andExpect {
            status { isOk() }
            content { string(containsString("<h1>Create user</h1>")) }
            content { string(containsString("name=\"_csrf\"")) }
            content { string(containsString("<option value=\"Female\">Female</option>")) }
        }
        mockMvc.post("/new-user") {
            param("username", username)
            param("password", password)
        }.andExpect { status { isForbidden() } }
        assertTrue(eventStore.readStream(Users.userStream(username)).isEmpty())
    }

    private fun createUser(
        username: String,
        password: String,
        name: String = "Test Runner",
        gender: String = "Male",
        birthdate: String = "1985-04-12",
    ): ResultActionsDsl = mockMvc.post("/new-user") {
        with(csrfToken())
        param("username", username)
        param("password", password)
        param("name", name)
        param("gender", gender)
        param("birthdate", birthdate)
    }
}
