package dk.nextstep.runningcoach.usermanagement

import dk.nextstep.runningcoach.eventstore.EventStore
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.time.Period
import org.springframework.stereotype.Component

/**
 * Feature-001 AGG-01 "Athlete": the fixed personal data. Age is not stored; it is always calculated from Birthdate and
 * is used, among other things, for the default LT HR and default max HR in Feature-002 (CMD-01).
 */
data class Athlete(val username: String, val name: String, val gender: String, val birthdate: LocalDate) {

    /** Age in whole years on [date]. */
    fun age(date: LocalDate): Int = Period.between(birthdate, date).years
}

/**
 * The athletes: the predefined athlete that belongs to the static login, and the athletes created for new users
 * (Feature-014 "Create athlete"). An athlete is not a user but has one; Athlete and Coach both read athletes.
 */
@Component
class Athletes(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    /** The predefined athlete, or the athlete created for the user (Feature-014 EVT-02 "Athlete created", stream `athlete:<username>`). */
    fun find(username: String): Athlete? =
        PREDEFINED.takeIf { it.username == username }
            ?: eventStore.readStream(Users.athleteStream(username)).firstOrNull { it.type == AthleteCreated.TYPE }
                ?.let { jsonMapper.readValue(it.data, AthleteCreated::class.java) }
                ?.let { Athlete(it.username, it.name, it.gender, it.birthdate) }

    companion object {
        /** Feature-001: "the athlete Toke Boisen, Male, born 23 March 1978". */
        val PREDEFINED = Athlete(StaticLoginConfig.USERNAME, "Toke Boisen", "Male", LocalDate.of(1978, 3, 23))
    }
}
