package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

// Bounded context User Management, use case "Create user": ProducktOwner/contexts/user-management/features/Feature-001-create-user.md

/**
 * CMD-02 "Create user": what VIEW-01 "New user" sends (Username, Password, Name, Gender, Birthdate, Health data consent and
 * AI coach feedback). The two choices are checkboxes: any value means chosen.
 */
data class CreateUser(
    val username: String? = null,
    val password: String? = null,
    val name: String? = null,
    val gender: String? = null,
    val birthdate: String? = null,
    val healthDataConsent: String? = null,
    val aiCoachFeedback: String? = null,
) {
    val consentsToHealthData: Boolean get() = !healthDataConsent.isNullOrBlank()
    val wantsAiCoachFeedback: Boolean get() = !aiCoachFeedback.isNullOrBlank()
}

/** EVT-03 "Create user failed": the answer to VIEW-01 with the reasons. It changes no state, so it is not stored. */
class CreateUserFailed(val reasons: List<String>) : RuntimeException(reasons.joinToString(" "))

/**
 * CMD-02 "Create user" → AGG-02 User → EVT-02 "User created" or EVT-03 "Create user failed", and SVC-01 "Create athlete",
 * which reacts to EVT-02 and performs CMD-01 "Create athlete" → AGG-01 Athlete → EVT-01 "Athlete created" in the same
 * request (resolved question "Creating users").
 */
@Service
@Profile(Apps.ADMINISTRATION)
class CreateUserService(
    private val users: Users,
    private val passwordEncoder: PasswordEncoder,
    private val clock: Clock,
) {

    /**
     * CMD-02 "Create user". Returns EVT-02 "User created"; throws [CreateUserFailed] (EVT-03) with the reasons. Athlete
     * Profile creates the athlete when EVT-02 arrives (Feature-014 "Create athlete").
     */
    fun createUser(command: CreateUser): UserCreated {
        val username = Users.normalize(command.username.orEmpty())
        val password = command.password.orEmpty()
        val name = command.name.orEmpty().trim()
        val gender = command.gender.orEmpty().trim()
        val birthdate = parseDate(command.birthdate)

        val reasons = buildList {
            if (!EMAIL.matches(username)) add("Enter a valid email address as username.")
            else if (taken(username)) add("The username is taken.")
            if (password.length !in PASSWORD_LENGTH) add("The password must be ${PASSWORD_LENGTH.first} to ${PASSWORD_LENGTH.last} characters.")
            if (name.isEmpty()) add("Enter your name.")
            if (gender !in GENDERS) add("Choose a gender: ${GENDERS.joinToString(", ")}.")
            if (birthdate == null || !birthdate.isBefore(LocalDate.now(clock))) add("Enter a birthdate before today.")
            if (command.wantsAiCoachFeedback && !command.consentsToHealthData) add("Coach feedback with AI requires consent to health data.")
        }
        if (reasons.isNotEmpty()) throw CreateUserFailed(reasons)

        // EVT-02 "User created": the password only as a BCrypt hash.
        val created = UserCreated(
            username, checkNotNull(passwordEncoder.encode(password)), name, gender, checkNotNull(birthdate),
            healthDataConsent = command.consentsToHealthData,
            aiCoachFeedback = command.wantsAiCoachFeedback,
        )
        try {
            users.record(created)
        } catch (e: WrongExpectedVersionException) {
            // Someone created the same username at the same time.
            throw CreateUserFailed(listOf("The username is taken."))
        }
        return created
    }

    private fun taken(username: String): Boolean =
        username == Users.normalize(StaticLoginConfig.USERNAME) || users.user(username) != null

    private fun parseDate(text: String?): LocalDate? =
        try {
            text?.trim()?.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
        } catch (e: DateTimeParseException) {
            null
        }

    companion object {
        /** An email address: something@something.something, without spaces (B16). */
        private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")

        /** The password's length in characters (B16). */
        val PASSWORD_LENGTH = 12..128

        /** The genders AGG-01 Athlete can have. */
        val GENDERS = listOf("Male", "Female", "Other")
    }
}
