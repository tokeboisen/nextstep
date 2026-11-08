package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import java.time.LocalDate
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Bounded context User Management, use case "Create new athlete": ProducktOwner/contexts/user-management/features/Feature-001-create-new-athlete.md

/**
 * EVT-02 "User created" (AGG-02 User: Username, Password, Name, Gender, Birthdate). [passwordHash] is the password as a
 * BCrypt hash; the password itself is never stored.
 */
data class UserCreated(
    val username: String,
    val passwordHash: String,
    val name: String,
    val gender: String,
    val birthdate: LocalDate,
) {
    companion object {
        const val TYPE = "UserCreated"
    }
}

/** EVT-01 "Athlete created" (AGG-01 Athlete: Username, Name, Gender, Birthdate), related to the user by the username. */
data class AthleteCreated(val username: String, val name: String, val gender: String, val birthdate: LocalDate) {
    companion object {
        const val TYPE = "AthleteCreated"
    }
}

/**
 * Created users and athletes in the event store. Each user has the stream `user:<username>` with EVT-02, and each athlete
 * the stream `athlete:<username>` with EVT-01. The username is in lower case (resolved question "Creating users").
 */
@Component
class Users(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    /** The created user with [username], or null. The predefined user (static login) is not in the event store. */
    fun user(username: String): UserCreated? =
        eventStore.readStream(userStream(username)).firstOrNull { it.type == UserCreated.TYPE }
            ?.let { jsonMapper.readValue(it.data, UserCreated::class.java) }

    /** The created athlete for [username], or null. */
    fun athlete(username: String): AthleteCreated? =
        eventStore.readStream(athleteStream(username)).firstOrNull { it.type == AthleteCreated.TYPE }
            ?.let { jsonMapper.readValue(it.data, AthleteCreated::class.java) }

    /**
     * Records EVT-02 as the first event in the user's stream. Two users with the same username cannot both be created:
     * the second append throws WrongExpectedVersionException.
     */
    fun record(event: UserCreated) {
        eventStore.append(userStream(event.username), 0L, listOf(NewEvent(UserCreated.TYPE, event)))
    }

    /** Records EVT-01 as the first event in the athlete's stream. */
    fun record(event: AthleteCreated) {
        eventStore.append(athleteStream(event.username), 0L, listOf(NewEvent(AthleteCreated.TYPE, event)))
    }

    companion object {
        /** The username as it is stored and looked up: trimmed and in lower case. */
        fun normalize(username: String): String = username.trim().lowercase()

        fun userStream(username: String) = "user:${normalize(username)}"

        fun athleteStream(username: String) = "athlete:${normalize(username)}"
    }
}
