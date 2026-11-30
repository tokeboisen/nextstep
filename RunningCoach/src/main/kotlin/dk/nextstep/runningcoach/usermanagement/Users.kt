package dk.nextstep.runningcoach.usermanagement

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import java.time.LocalDate
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context User Management, use case "Create user": ProducktOwner/contexts/user-management/features/Feature-001-create-user.md

/**
 * EVT-02 "User created" (AGG-02 User: Username, Password, Name, Gender, Birthdate, Health data consent, AI coach
 * feedback). [passwordHash] is the password as a BCrypt hash; the password itself is never stored. [healthDataConsent] and
 * [aiCoachFeedback] are the user's choices on "New user" (version 30); users created before have neither.
 */
data class UserCreated(
    val username: String,
    val passwordHash: String,
    val name: String,
    val gender: String,
    val birthdate: LocalDate,
    val healthDataConsent: Boolean = false,
    val aiCoachFeedback: Boolean = false,
) {
    companion object {
        const val TYPE = "UserCreated"
    }
}

/**
 * Feature-010 EVT-01 "Password reset" (AGG-01 User: Username, Password): the user's new password as a BCrypt hash. The
 * latest one replaces the hash in EVT-02 "User created".
 */
data class PasswordReset(val username: String, val passwordHash: String) {
    companion object {
        const val TYPE = "PasswordReset"
    }
}

/**
 * Feature-014 EVT-02 "Athlete created" (AGG-01 Athlete: Username, Name, Gender, Birthdate), related to the user by the
 * username. Recorded by the Athlete app ([dk.nextstep.runningcoach.athleteprofile.createathlete.CreateAthleteService]).
 */
data class AthleteCreated(
    val username: String,
    val name: String,
    val gender: String,
    val birthdate: LocalDate,
    /** The first choice of consent to health data (Feature-016); null for athletes created before it. */
    val healthDataConsent: Boolean? = null,
) {
    companion object {
        const val TYPE = "AthleteCreated"
    }
}

/** A created user as the user's stream describes it, with the stream's [version]. */
data class StoredUser(val user: UserCreated, val version: Long)

/**
 * Created users in Administration's event store. Each user has the stream `user:<username>` with EVT-02 (and Feature-010
 * EVT-01 "Password reset"); the athlete, who has the user, has the stream `athlete:<username>` in the Athlete app
 * (Feature-014). The username is in lower case (resolved question "Creating users").
 */
@Component
@Profile(Apps.ADMINISTRATION)
class Users(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    /**
     * The created user with [username] and its current password hash (the latest Feature-010 EVT-01 "Password reset", or
     * else the one in EVT-02 "User created"), or null. The predefined user (static login) is not in the event store.
     */
    fun user(username: String): UserCreated? = stored(username)?.user

    /** The created user with the stream's version, for appending EVT-01 "Password reset" with optimistic concurrency. */
    fun stored(username: String): StoredUser? {
        val events = eventStore.readStream(userStream(username))
        var user = events.firstOrNull { it.type == UserCreated.TYPE }?.let { jsonMapper.readValue(it.data, UserCreated::class.java) }
            ?: return null
        for (event in events.filter { it.type == PasswordReset.TYPE }) {
            user = user.copy(passwordHash = jsonMapper.readValue(event.data, PasswordReset::class.java).passwordHash)
        }
        return StoredUser(user, events.last().version)
    }

    /** All created users in the order they were created (Feature-010 VIEW-01 "Users"). */
    fun all(): List<UserCreated> =
        eventStore.eventsOfType(UserCreated.TYPE).map { jsonMapper.readValue(it.data, UserCreated::class.java) }

    /** Records Feature-010 EVT-01 "Password reset" in the user's stream on top of [expectedVersion]. */
    fun record(event: PasswordReset, expectedVersion: Long) {
        eventStore.append(userStream(event.username), expectedVersion, listOf(NewEvent(PasswordReset.TYPE, event)))
    }

    /**
     * Records EVT-02 as the first event in the user's stream. Two users with the same username cannot both be created:
     * the second append throws WrongExpectedVersionException.
     */
    fun record(event: UserCreated) {
        eventStore.append(userStream(event.username), 0L, listOf(NewEvent(UserCreated.TYPE, event)))
    }

    companion object {
        /** The username as it is stored and looked up: trimmed and in lower case. */
        fun normalize(username: String): String = username.trim().lowercase()

        fun userStream(username: String) = "user:${normalize(username)}"

        fun athleteStream(username: String) = "athlete:${normalize(username)}"
    }
}
