package dk.nextstep.runningcoach.usermanagement

import java.time.LocalDate
import java.time.Period
import org.springframework.stereotype.Component

/**
 * Feature-001 AGG-01 "Athlete": de faste personlige data. Alder gemmes ikke; den beregnes altid fra Birthdate og
 * bruges bl.a. til default LT HR og default max HR i Feature-002 (CMD-01).
 */
data class Athlete(val username: String, val name: String, val gender: String, val birthdate: LocalDate) {

    /** Alder i hele år på [date]. */
    fun age(date: LocalDate): Int = Period.between(birthdate, date).years
}

/**
 * Atleterne. Create user er slået fra (Feature-001), så der findes kun den foruddefinerede atlet, der hører til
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
