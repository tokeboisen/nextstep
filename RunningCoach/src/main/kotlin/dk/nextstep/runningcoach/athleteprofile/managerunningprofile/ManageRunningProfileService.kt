package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * En Command er afvist, fordi data bryder en regel i Feature-002. [message] er begrundelsen, som VIEW-01 viser
 * atleten, og er derfor på engelsk.
 */
class InvalidRunningProfileException(message: String) : RuntimeException(message)

/**
 * Body til CMD-01 "Set LT HR and LT Pace". [ltPace] er sekunder pr. km. [maxHr] er valgfri (B9). Med
 * [ltUnknown] kender atleten ikke sin LT: systemet sætter LT HR til 89 % af max HR og LT pace til 6:00, og
 * [ltHr] og [ltPace] ignoreres. Tal tages som decimaltal, så et tal, der ikke er helt, kan afvises med en
 * begrundelse.
 */
data class SetLtHrAndLtPace(
    val ltHr: BigDecimal? = null,
    val ltPace: BigDecimal? = null,
    val maxHr: BigDecimal? = null,
    val ltUnknown: Boolean = false,
)

/** Body til CMD-02 "Set current weekly distance" i km. */
data class SetCurrentWeeklyDistance(val weeklyDistance: BigDecimal? = null)

/** Body til CMD-03 "Set available days": de tilgængelige dage; dage, der ikke er med, er ikke tilgængelige. */
data class SetAvailableDays(val days: List<AvailableDayInput?>? = null)

data class AvailableDayInput(val day: DayOfWeek? = null, val focus: TrainingFocus? = null, val secondarySession: Boolean = false)

/** Publiceres, når EVT-02 "LT updated" er gemt, så SVC-01 "Athlete zones calculator" kan reagere. */
data class LtUpdatedRecorded(val athlete: Athlete, val event: LtUpdated)

/** Kommandoerne, som atleten udfører fra VIEW-01 "Athlete running profile". */
@Service
class ManageRunningProfileService(
    private val profiles: AthleteRunningProfiles,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-01 "Set LT HR and LT Pace": AGG-01 Athlete → EVT-02 "LT updated" (US-01). SVC-01 reagerer på EVT-02 og
     * beregner zonerne (EVT-05).
     *
     * Puls er altid et helt tal over 0 (B7), og max HR er valgfri; uden den bruges default max HR (B9). Værdier,
     * der ikke kan give zoner efter reglerne, afvises, før noget gemmes, så EVT-02 altid følges af EVT-05.
     */
    fun setLtHrAndLtPace(athlete: Athlete, command: SetLtHrAndLtPace) {
        val maxHr = command.maxHr?.let { wholeNumberAboveZero(it) ?: throw invalid("Max HR must be a whole number greater than 0.") }
        val defaultMaxHr = AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock)))
        val event = if (command.ltUnknown) {
            LtUpdated(AthleteZones.estimatedLtHr(maxHr ?: defaultMaxHr), AthleteZones.ESTIMATED_LT_PACE, maxHr, estimated = true)
        } else {
            val ltHr = command.ltHr?.let(::wholeNumberAboveZero) ?: throw invalid("LT HR must be a whole number greater than 0.")
            val ltPace = command.ltPace?.let(::wholeNumberAboveZero)
                ?: throw invalid("LT pace must be a whole number of seconds per km greater than 0.")
            LtUpdated(ltHr, ltPace, maxHr, estimated = false)
        }
        if (maxHr == null && defaultMaxHr <= event.ltHr) {
            throw invalid(
                "LT HR must be lower than the default max HR of $defaultMaxHr (208 − 0.7 × age), because Garmin zone Z5 " +
                    "goes from LT HR up to max HR. Enter your max HR.",
            )
        }
        try {
            AthleteZones.calculate(event.ltHr, event.ltPace, maxHr ?: defaultMaxHr)
        } catch (e: InvalidZonesException) {
            throw invalid(checkNotNull(e.message))
        }
        profiles.append(athlete, profiles.load(athlete).version, LtUpdated.TYPE, event)
        publisher.publishEvent(LtUpdatedRecorded(athlete, event))
    }

    /** CMD-02 "Set current weekly distance": AGG-02 Athlete → EVT-03 "Weekly distance set" (US-02). */
    fun setCurrentWeeklyDistance(athlete: Athlete, command: SetCurrentWeeklyDistance) {
        val weeklyDistance = command.weeklyDistance?.takeIf { it.signum() >= 0 }
            ?: throw invalid("Weekly distance must be a number of km, 0 or more.")
        profiles.append(athlete, profiles.load(athlete).version, WeeklyDistanceSet.TYPE, WeeklyDistanceSet(weeklyDistance))
    }

    /**
     * CMD-03 "Set available days": AGG-03 Athlete → EVT-04 "Available days set" (US-03).
     *
     * Hver tilgængelig dag har ét hovedpas med et training focus og højst ét sekundært pas (B11). Speed og
     * Threshold/tempo afvises på dage i træk med en forklaring (resolved question 6); søndag og den følgende
     * mandag tæller som dage i træk.
     */
    fun setAvailableDays(athlete: Athlete, command: SetAvailableDays) {
        val input = command.days ?: throw invalid("Available days are missing.")
        val days = input.map { entry ->
            val day = entry?.day ?: throw invalid("Each available day must name its day of the week.")
            val focus = entry.focus ?: throw invalid("${name(day)} must have a training focus.")
            AvailableDay(day, focus, entry.secondarySession)
        }
        days.groupBy { it.day }.entries.firstOrNull { it.value.size > 1 }?.let { (day, _) ->
            throw invalid("${name(day)} is listed more than once. A day has one primary session and at most one secondary session.")
        }
        val byDay = days.associateBy { it.day }
        for (first in days.sortedBy { it.day }) {
            val next = byDay[first.day.plus(1)] ?: continue
            if (first.focus.quality && next.focus.quality) {
                throw invalid(
                    "${name(first.focus)} on ${name(first.day)} and ${name(next.focus)} on ${name(next.day)} are on consecutive days. " +
                        "Speed and Threshold/tempo are quality workouts, and two quality workouts are never on consecutive days." +
                        if (first.day == DayOfWeek.SUNDAY) " Sunday and the following Monday count as consecutive days." else "",
                )
            }
        }
        profiles.append(athlete, profiles.load(athlete).version, AvailableDaysSet.TYPE, AvailableDaysSet(days.sortedBy { it.day }))
    }

    private fun wholeNumberAboveZero(value: BigDecimal): Int? =
        value.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }?.let { runCatching { it.intValueExact() }.getOrNull() }

    private fun invalid(message: String) = InvalidRunningProfileException(message)

    companion object {
        fun name(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

        /** Navnene fra CMD-03's beskrivelse. */
        fun name(focus: TrainingFocus): String = when (focus) {
            TrainingFocus.RECOVERY -> "Recovery"
            TrainingFocus.EASY_RUN -> "Easy run"
            TrainingFocus.SPEED -> "Speed"
            TrainingFocus.THRESHOLD_TEMPO -> "Threshold/tempo"
            TrainingFocus.LONG_RUN -> "Long run"
        }
    }
}
