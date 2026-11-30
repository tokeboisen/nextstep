package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ResponseBody

// Bounded context User Management, use case "Read privacy policy": ProducktOwner/contexts/user-management/features/Feature-013-read-privacy-policy.md

/** VIEW-01 "Privacy policy": the page /privacy, open to everyone, also before the user has an account. */
@Controller
@Profile(Apps.ADMINISTRATION)
class PrivacyPageController {

    private val page: String = ClassPathResource("pages/privacy.html").inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }

    @GetMapping("/privacy", produces = ["text/html;charset=UTF-8"])
    @ResponseBody
    fun privacyPolicy(): String = page
}
