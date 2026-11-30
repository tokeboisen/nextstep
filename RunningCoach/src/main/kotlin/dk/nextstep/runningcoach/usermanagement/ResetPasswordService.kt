package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

// Bounded context User Management, use case "Reset password": ProducktOwner/contexts/user-management/features/Feature-010-reset-password.md

/** CMD-01 "Reset password": what VIEW-01 "Users" sends (Username, New password). */
data class ResetPassword(val username: String? = null, val newPassword: String? = null)

/** EVT-02 "Reset password failed": the answer to VIEW-01 with the reasons. It changes no state, so it is not stored. */
class ResetPasswordFailed(val reasons: List<String>) : RuntimeException(reasons.joinToString(" "))

/**
 * CMD-01 "Reset password" → AGG-01 User → EVT-01 "Password reset" or EVT-02 "Reset password failed". Only the admin performs
 * it (VIEW-01 is under /admin, which requires the role ADMIN; resolved question "Who is the admin").
 */
@Service
@Profile(Apps.ADMINISTRATION)
class ResetPasswordService(
    private val users: Users,
    private val passwordEncoder: PasswordEncoder,
) {

    /** CMD-01. Returns EVT-01 "Password reset"; throws [ResetPasswordFailed] (EVT-02) with the reasons. */
    fun resetPassword(command: ResetPassword): PasswordReset {
        val username = Users.normalize(command.username.orEmpty())
        val password = command.newPassword.orEmpty()
        val stored = users.stored(username)
        val reasons = buildList {
            when {
                username == Users.normalize(StaticLoginConfig.USERNAME) ->
                    add("The predefined user's password is set outside the app and cannot be reset here.")
                stored == null -> add("The user does not exist.")
            }
            if (password.length !in CreateUserService.PASSWORD_LENGTH) {
                add("The password must be ${CreateUserService.PASSWORD_LENGTH.first} to ${CreateUserService.PASSWORD_LENGTH.last} characters.")
            }
        }
        if (reasons.isNotEmpty()) throw ResetPasswordFailed(reasons)

        // EVT-01 "Password reset": the new password only as a BCrypt hash.
        val reset = PasswordReset(username, checkNotNull(passwordEncoder.encode(password)))
        try {
            users.record(reset, checkNotNull(stored).version)
        } catch (e: WrongExpectedVersionException) {
            throw ResetPasswordFailed(listOf("The user was changed at the same time. Try again."))
        }
        return reset
    }
}
