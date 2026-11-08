package dk.nextstep.runningcoach.usermanagement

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
 * The athletes. Create user is disabled (Feature-001), so there is only the predefined athlete that belongs to
 * static login.
 */
@Component
class Athletes {

    fun find(username: String): Athlete? = PREDEFINED.takeIf { it.username == username }

    companion object {
        /** Feature-001: "the athlete Toke Boisen, Male, born 23 March 1978". */
        val PREDEFINED = Athlete(StaticLoginConfig.USERNAME, "Toke Boisen", "Male", LocalDate.of(1978, 3, 23))
    }
}
