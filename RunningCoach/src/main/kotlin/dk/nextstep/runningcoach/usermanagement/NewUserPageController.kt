package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.util.HtmlUtils

// Bounded context User Management, use case "Create user": ProducktOwner/contexts/user-management/features/Feature-001-create-user.md

/**
 * VIEW-01 "New user": the form for CMD-02 "Create user", opened from the login page. After EVT-01 "Athlete created" the
 * user is taken to the login page with a message; after EVT-03 "Create user failed" the form shows the reasons and keeps
 * what was entered, except the password. The page needs no login. The texts are in English (Feature-004, B4).
 */
@Controller
@Profile(Apps.ADMINISTRATION)
class NewUserPageController(private val service: CreateUserService) {

    private val template: String = ClassPathResource("pages/new-user.html").inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }

    @GetMapping("/new-user", produces = ["text/html;charset=UTF-8"])
    fun page(csrfToken: CsrfToken): ResponseEntity<String> = ResponseEntity.ok(render(csrfToken, CreateUser(), emptyList()))

    /** CMD-02 "Create user" from the form. */
    @PostMapping("/new-user", produces = ["text/html;charset=UTF-8"])
    fun createUser(@ModelAttribute command: CreateUser, csrfToken: CsrfToken): ResponseEntity<String> =
        try {
            service.createUser(command)
            ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", "/login?created").build()
        } catch (e: CreateUserFailed) {
            ResponseEntity.badRequest().body(render(csrfToken, command, e.reasons))
        }

    private fun render(csrfToken: CsrfToken, command: CreateUser, reasons: List<String>): String {
        val errors = if (reasons.isEmpty()) "" else
            """<div class="notice" role="alert"><h3>The user could not be created.</h3><ul class="rules">""" +
                reasons.joinToString("") { "<li>${HtmlUtils.htmlEscape(it)}</li>" } + "</ul></div>"
        val genders = (listOf("" to "Choose …") + CreateUserService.GENDERS.map { it to it }).joinToString("") { (value, label) ->
            val selected = if (value == command.gender) " selected" else ""
            """<option value="${HtmlUtils.htmlEscape(value)}"$selected>${HtmlUtils.htmlEscape(label)}</option>"""
        }
        return template
            .replace("{{errors}}", errors)
            .replace("{{username}}", HtmlUtils.htmlEscape(command.username.orEmpty()))
            .replace("{{name}}", HtmlUtils.htmlEscape(command.name.orEmpty()))
            .replace("{{birthdate}}", HtmlUtils.htmlEscape(command.birthdate.orEmpty()))
            .replace("{{genders}}", genders)
            .replace("{{healthDataConsent}}", if (command.consentsToHealthData) " checked" else "")
            .replace("{{aiCoachFeedback}}", if (command.wantsAiCoachFeedback) " checked" else "")
            .replace("{{csrfParameter}}", HtmlUtils.htmlEscape(csrfToken.parameterName))
            .replace("{{csrfToken}}", HtmlUtils.htmlEscape(csrfToken.token))
    }
}
