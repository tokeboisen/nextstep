package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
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
 * A Command is rejected because the data breaks a rule in Feature-002. [message] is the reason that VIEW-01 shows
 * the athlete, and is therefore in English.
 */
class InvalidRunningProfileException(message: String) : RuntimeException(message)

/**
 * Body for CMD-01 "Set LT HR and LT Pace". [ltPace] is seconds per km. [maxHr] is optional (B9). With
 * [ltUnknown] the athlete does not know their LT: the system sets LT HR to 89 % of max HR and LT pace to 6:00, and
 * [ltHr] and [ltPace] are ignored. Numbers are taken as decimals, so a number that is not whole can be rejected with
 * a reason.
 */
data class SetLtHrAndLtPace(
    val ltHr: BigDecimal? = null,
    val ltPace: BigDecimal? = null,
    val maxHr: BigDecimal? = null,
    val ltUnknown: Boolean = false,
)

/** Body for CMD-02 "Set current weekly distance" in km. */
data class SetCurrentWeeklyDistance(val weeklyDistance: BigDecimal? = null)

/** Body for CMD-03 "Set available days": the available days; days that are not included are not available. */
data class SetAvailableDays(val days: List<AvailableDayInput?>? = null)

data class AvailableDayInput(val day: DayOfWeek? = null, val focus: TrainingFocus? = null, val secondarySession: Boolean = false)

/** Published when EVT-02 "LT updated" has been stored, so SVC-01 "Athlete zones calculator" can react. */
data class LtUpdatedRecorded(val athlete: Athlete, val event: LtUpdated)

/** The commands the athlete performs from VIEW-01 "Athlete running profile". */
@Service
@Profile(Apps.ATHLETE)
class ManageRunningProfileService(
    private val profiles: AthleteRunningProfiles,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {

    /**
     * CMD-01 "Set LT HR and LT Pace": AGG-01 Athlete → EVT-02 "LT updated" (US-01). SVC-01 reacts to EVT-02 and
     * calculates the zones (EVT-05).
     *
     * Heart rate is always a whole number above 0 (B7), and max HR is optional; without it the default max HR is used (B9).
     * Values that cannot give zones by the rules are rejected before anything is stored, so EVT-02 is always followed by EVT-05.
     */
    fun setLtHrAndLtPace(athlete: Athlete, command: SetLtHrAndLtPace) {
        // Without consent to health data the health features are paused (Feature-016).
        consents.require(athlete)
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
                "LT HR must be lower than the default max HR of $defaultMaxHr (208 − 0.7 × age), because HR zone Z5 " +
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
     * Each available day has one primary workout with a training focus and at most one secondary workout (B11). Speed and
     * Threshold/tempo are rejected on consecutive days with an explanation (resolved question 6); Sunday and the following
     * Monday count as consecutive days.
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

        /** The names from CMD-03's description. */
        fun name(focus: TrainingFocus): String = when (focus) {
            TrainingFocus.RECOVERY -> "Recovery"
            TrainingFocus.EASY_RUN -> "Easy run"
            TrainingFocus.SPEED -> "Speed"
            TrainingFocus.THRESHOLD_TEMPO -> "Threshold/tempo"
            TrainingFocus.LONG_RUN -> "Long run"
        }
    }
}
