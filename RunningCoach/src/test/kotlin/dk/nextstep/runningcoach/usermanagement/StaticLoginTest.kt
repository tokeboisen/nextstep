package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.IntegrationTest
import dk.nextstep.runningcoach.trainingplan.TestTrainingPlans
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlans
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig.Companion.REMEMBER_ME_COOKIE
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig.Companion.REMEMBER_ME_VALIDITY
import dk.nextstep.runningcoach.usermanagement.StaticLoginConfig.Companion.USERNAME
import jakarta.servlet.http.Cookie
import java.time.LocalDate
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.endsWith
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated
import org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * Feature-001, the rules about login: the predefined user with the static login, whose password only exists as a hash
 * outside the code, and the athlete stays logged in with a cookie (B3). Create user is tested in CreateUserTest.
 */
class StaticLoginTest : IntegrationTest() {

    @Autowired
    private lateinit var trainingPlans: TrainingPlans

    private val api = "/api/training-plan"

    @Test
    fun `An API request without login is rejected`() {
        mockMvc.get(api).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `The app without login sends the athlete to the login page`() {
        mockMvc.get("/").andExpect {
            status { is3xxRedirection() }
            header { string("Location", endsWith("/login")) }
        }
    }

    @Test
    fun `The login page is in English and links to Create user`() {
        mockMvc.get("/login").andExpect {
            status { isOk() }
            content { contentType("text/html;charset=UTF-8") }
            content { string(containsString("<h1>Log in</h1>")) }
            content { string(containsString("Username")) }
            content { string(containsString("Password")) }
            content { string(containsString("name=\"_csrf\"")) }
            content { string(containsString("href=\"/new-user\"")) }
            content { string(not(containsString("Wrong username or password."))) }
        }
    }

    @Test
    fun `A wrong password is rejected`() {
        login(USERNAME, "not-$password").andExpect {
            match(unauthenticated())
            redirectedUrl("/login?error")
            // A failed login deletes any remember-me cookie.
            cookie { maxAge(REMEMBER_ME_COOKIE, 0) }
        }
        mockMvc.get("/login?error").andExpect { content { string(containsString("Wrong username or password.")) } }
    }

    @Test
    fun `Another username is rejected`() {
        login("someone-else@example.com", password).andExpect {
            match(unauthenticated())
            redirectedUrl("/login?error")
        }
    }

    @Test
    fun `The predefined user logs in on the login page and stays logged in with a cookie`() {
        // As in the browser: the login page gives the CSRF cookie and the hidden field _csrf, which the form sends.
        val page = mockMvc.get("/login").andReturn()
        val csrfCookie = checkNotNull(page.response.getCookie("XSRF-TOKEN"))
        val csrfField = checkNotNull(Regex("""name="_csrf" value="([^"]+)"""").find(page.response.contentAsString)).groupValues[1]

        val login = mockMvc.post("/login") {
            cookie(csrfCookie)
            param("username", USERNAME)
            param("password", password)
            param("_csrf", csrfField)
        }.andExpect {
            match(authenticated().withUsername(USERNAME))
            redirectedUrl("/")
            cookie {
                exists(REMEMBER_ME_COOKIE)
                httpOnly(REMEMBER_ME_COOKIE, true)
                maxAge(REMEMBER_ME_COOKIE, REMEMBER_ME_VALIDITY.seconds.toInt())
            }
        }.andReturn()
        val rememberMe = checkNotNull(login.response.getCookie(REMEMBER_ME_COOKIE))

        // A new request without a session: the cookie alone logs the athlete in.
        mockMvc.get(api) { cookie(rememberMe) }.andExpect { status { isOk() } }
    }

    @Test
    fun `A login without a CSRF token is rejected`() {
        mockMvc.post("/login") {
            param("username", USERNAME)
            param("password", password)
        }.andExpect {
            status { isForbidden() }
            match(unauthenticated())
        }
    }

    @Test
    fun `A forged remember-me cookie is rejected`() {
        mockMvc.get(api) { cookie(Cookie(REMEMBER_ME_COOKIE, "dG9rZUBsb2VuYnJvLmRrOjk5OTk5OTk5OTk5OTk6U0hBMjU2OmFiYw")) }
            .andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `A command without a CSRF token is rejected`() {
        mockMvc.post("/api/training-plans/5k-2026/workouts/any/mark-workout-completed") { with(athlete()) }
            .andExpect { status { isForbidden() } }
    }

    // The web app reads the token in the cookie XSRF-TOKEN and sends it in the header X-XSRF-TOKEN.
    @Test
    fun `A command with the token from the XSRF-TOKEN cookie is accepted`() {
        val plan = TestTrainingPlans.plan(
            TestTrainingPlans.uniqueId("csrf"),
            LocalDate.of(2026, 11, 2),
            weeks = 1,
            workouts = listOf(TestTrainingPlans.workout(week = 1, day = 1)),
        ).also { trainingPlans.record(it) }
        val workout = plan.workouts.single()

        val read = mockMvc.get("/api/training-plans/${plan.id}") { with(athlete()) }
            .andExpect {
                status { isOk() }
                cookie {
                    exists("XSRF-TOKEN")
                    httpOnly("XSRF-TOKEN", false)
                }
            }
            .andReturn()
        val token = checkNotNull(read.response.getCookie("XSRF-TOKEN"))
        val command = "/api/training-plans/${plan.id}/workouts/${workout.id}/mark-workout-completed"

        mockMvc.post(command) {
            with(athlete())
            cookie(token)
            header("X-XSRF-TOKEN", "not-${token.value}")
        }.andExpect { status { isForbidden() } }
        mockMvc.post(command) {
            with(athlete())
            cookie(token)
            header("X-XSRF-TOKEN", token.value)
        }.andExpect { status { isNoContent() } }
    }

    private fun login(username: String, password: String) =
        mockMvc.post("/login") {
            with(csrfToken())
            param("username", username)
            param("password", password)
        }
}
