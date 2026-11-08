package dk.nextstep.runningcoach.usermanagement

import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.io.ClassPathResource
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.util.HtmlUtils

/**
 * Login-siden til static login (Feature-001). Den har kun brugernavn og password: Create user (VIEW-01
 * "New user", CMD-02) er slået fra. Teksterne er på engelsk (Feature-004, B4).
 */
@Controller
class LoginPageController {

    private val template: String = ClassPathResource("pages/login.html").inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }

    @GetMapping("/login", produces = ["text/html;charset=UTF-8"])
    @ResponseBody
    fun loginPage(csrfToken: CsrfToken, request: HttpServletRequest): String =
        template
            .replace("{{csrfParameter}}", HtmlUtils.htmlEscape(csrfToken.parameterName))
            .replace("{{csrfToken}}", HtmlUtils.htmlEscape(csrfToken.token))
            // /login?error: login mislykkedes (failureUrl i StaticLoginConfig).
            .replace("{{error}}", if (request.parameterMap.containsKey("error")) ERROR else "")

    private companion object {
        const val ERROR = """<div class="notice" role="alert"><h3>Wrong username or password.</h3></div>"""
    }
}
