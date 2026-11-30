package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.util.HtmlUtils

// Bounded context User Management, use case "Reset password": ProducktOwner/contexts/user-management/features/Feature-010-reset-password.md

/**
 * VIEW-01 "Users" for the admin: the created users and the form for CMD-01 "Reset password". After EVT-01 "Password reset"
 * the page says that the password has been reset; after EVT-02 "Reset password failed" it shows the reasons. Only the
 * admin can open it (every page under /admin requires the role ADMIN). The texts are in English (Feature-004, B4).
 */
@Controller
@Profile(Apps.ADMINISTRATION)
class AdminUsersPageController(
    private val users: Users,
    private val service: ResetPasswordService,
) {

    private val template: String = ClassPathResource("pages/admin-users.html").inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }

    @GetMapping("/admin/users", produces = ["text/html;charset=UTF-8"])
    fun page(csrfToken: CsrfToken, @RequestParam(required = false) reset: String?): ResponseEntity<String> {
        val message = reset?.let { """<div class="notice ok" role="status"><h3>The password for ${HtmlUtils.htmlEscape(it)} has been reset.</h3></div>""" }
        return ResponseEntity.ok(render(csrfToken, message.orEmpty(), selected = reset))
    }

    /** CMD-01 "Reset password" from the form. */
    @PostMapping("/admin/users/reset-password", produces = ["text/html;charset=UTF-8"])
    fun resetPassword(@ModelAttribute command: ResetPassword, csrfToken: CsrfToken): ResponseEntity<String> =
        try {
            val reset = service.resetPassword(command)
            val location = "/admin/users?reset=" + URLEncoder.encode(reset.username, StandardCharsets.UTF_8)
            ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", location).build()
        } catch (e: ResetPasswordFailed) {
            val message = """<div class="notice" role="alert"><h3>The password could not be reset.</h3><ul class="rules">""" +
                e.reasons.joinToString("") { "<li>${HtmlUtils.htmlEscape(it)}</li>" } + "</ul></div>"
            ResponseEntity.badRequest().body(render(csrfToken, message, selected = command.username))
        }

    private fun render(csrfToken: CsrfToken, message: String, selected: String?): String {
        val all = users.all()
        val list = if (all.isEmpty()) {
            "<p class=\"muted\" style=\"margin:0\">No users have been created yet.</p>"
        } else {
            "<ul class=\"rules\">" + all.joinToString("") { "<li><b>${HtmlUtils.htmlEscape(it.username)}</b> – ${HtmlUtils.htmlEscape(it.name)}</li>" } + "</ul>"
        }
        val options = (listOf("" to "Choose …") + all.map { it.username to it.username }).joinToString("") { (value, label) ->
            val isSelected = if (value.isNotEmpty() && value == selected?.let(Users::normalize)) " selected" else ""
            """<option value="${HtmlUtils.htmlEscape(value)}"$isSelected>${HtmlUtils.htmlEscape(label)}</option>"""
        }
        return template
            .replace("{{message}}", message)
            .replace("{{users}}", list)
            .replace("{{options}}", options)
            .replace("{{csrfParameter}}", HtmlUtils.htmlEscape(csrfToken.parameterName))
            .replace("{{csrfToken}}", HtmlUtils.htmlEscape(csrfToken.token))
    }
}
