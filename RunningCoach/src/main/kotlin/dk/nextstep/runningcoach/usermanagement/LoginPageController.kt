package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.io.ClassPathResource
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.util.HtmlUtils

/**
 * The login page (Feature-001): username and password, and a link to VIEW-01 "New user" (Create user). After a user has
 * been created (EVT-01 "Athlete created"), it says so. The texts are in English (Feature-004, B4).
 */
@Controller
@Profile(Apps.ADMINISTRATION)
class LoginPageController {

    private val template: String = ClassPathResource("pages/login.html").inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }

    @GetMapping("/login", produces = ["text/html;charset=UTF-8"])
    @ResponseBody
    fun loginPage(csrfToken: CsrfToken, request: HttpServletRequest): String =
        template
            .replace("{{csrfParameter}}", HtmlUtils.htmlEscape(csrfToken.parameterName))
            .replace("{{csrfToken}}", HtmlUtils.htmlEscape(csrfToken.token))
            // /login?error: login failed (failureUrl in StaticLoginConfig).
            .replace("{{error}}", if (request.parameterMap.containsKey("error")) ERROR else "")
            // /login?created: VIEW-01 "New user" has created the user.
            .replace("{{created}}", if (request.parameterMap.containsKey("created")) CREATED else "")

    private companion object {
        const val ERROR = """<div class="notice" role="alert"><h3>Wrong username or password.</h3></div>"""
        const val CREATED = """<div class="notice ok" role="status"><h3>Your user has been created. Log in.</h3></div>"""
    }
}
