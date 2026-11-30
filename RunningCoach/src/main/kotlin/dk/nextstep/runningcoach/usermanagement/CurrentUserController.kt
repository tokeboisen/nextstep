package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

// Bounded context User Management, use case "Reset password": ProducktOwner/contexts/user-management/features/Feature-010-reset-password.md

/** The logged-in user: [admin] is true for the admin, who sees the link to Feature-010 VIEW-01 "Users". */
data class CurrentUser(val username: String, val admin: Boolean)

/** Tells the app who is logged in, so the tab "Profile" shows the link to VIEW-01 "Users" only to the admin. */
@RestController
@Profile(Apps.ADMINISTRATION)
class CurrentUserController {

    @GetMapping("/api/current-user")
    fun currentUser(authentication: Authentication): CurrentUser =
        CurrentUser(authentication.name, authentication.authorities.any { it.authority == "ROLE_${StaticLoginConfig.ADMIN}" })
}
