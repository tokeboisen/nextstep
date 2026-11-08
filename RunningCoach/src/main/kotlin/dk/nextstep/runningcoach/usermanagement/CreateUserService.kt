package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

// Bounded context User Management, use case "Create new athlete": ProducktOwner/contexts/user-management/features/Feature-001-create-new-athlete.md

/** CMD-02 "Create user": what VIEW-01 "New user" sends (Username, Password, Name, Gender, Birthdate). */
data class CreateUser(
    val username: String? = null,
    val password: String? = null,
    val name: String? = null,
    val gender: String? = null,
    val birthdate: String? = null,
)

/** EVT-03 "Create user failed": the answer to VIEW-01 with the reasons. It changes no state, so it is not stored. */
class CreateUserFailed(val reasons: List<String>) : RuntimeException(reasons.joinToString(" "))

/**
 * CMD-02 "Create user" → AGG-02 User → EVT-02 "User created" or EVT-03 "Create user failed", and SVC-01 "Create athlete",
 * which reacts to EVT-02 and performs CMD-01 "Create athlete" → AGG-01 Athlete → EVT-01 "Athlete created" in the same
 * request (resolved question "Creating users").
 */
@Service
class CreateUserService(
    private val users: Users,
    private val passwordEncoder: PasswordEncoder,
    private val clock: Clock,
) {

    /** CMD-02 and SVC-01. Returns EVT-01 "Athlete created"; throws [CreateUserFailed] (EVT-03) with the reasons. */
    fun createUser(command: CreateUser): AthleteCreated {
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
        }
        if (reasons.isNotEmpty()) throw CreateUserFailed(reasons)

        // EVT-02 "User created": the password only as a BCrypt hash.
        val created = UserCreated(username, checkNotNull(passwordEncoder.encode(password)), name, gender, checkNotNull(birthdate))
        try {
            users.record(created)
        } catch (e: WrongExpectedVersionException) {
            // Someone created the same username at the same time.
            throw CreateUserFailed(listOf("The username is taken."))
        }
        return createAthlete(created)
    }

    /** SVC-01 "Create athlete" reacts to EVT-02 and performs CMD-01 "Create athlete" → EVT-01, related by the username. */
    private fun createAthlete(user: UserCreated): AthleteCreated =
        AthleteCreated(user.username, user.name, user.gender, user.birthdate).also(users::record)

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
