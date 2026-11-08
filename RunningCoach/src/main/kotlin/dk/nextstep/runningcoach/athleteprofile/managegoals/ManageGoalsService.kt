package dk.nextstep.runningcoach.athleteprofile.managegoals

import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * En Command er afvist, fordi data bryder en regel i Feature-006. [message] er begrundelsen, som VIEW-01 viser
 * atleten, og er derfor på engelsk.
 */
class InvalidGoalException(message: String) : RuntimeException(message)

/**
 * Body til CMD-01 "Set primary goal". [distance] er navnet på en [GoalDistance] (ikke "Run longer");
 * [distanceInKm] bruges kun med `DISTANCE_IN_KM`. [date] er ISO-datoen (YYYY-MM-DD). [targetTime] er valgfri og i
 * sekunder. Felterne tages som tekst og decimaltal, så forkerte værdier kan afvises med en begrundelse.
 */
data class SetPrimaryGoal(
    val distance: String? = null,
    val distanceInKm: BigDecimal? = null,
    val date: String? = null,
    val targetTime: BigDecimal? = null,
)

/** Body til CMD-02 "Plan test races": alle planlagte testløb; et testløb, der ikke er med, er fjernet. */
data class PlanTestRaces(val testRaces: List<TestRaceInput?>? = null)

data class TestRaceInput(val distance: String? = null, val date: String? = null)

/** Publiceres, når EVT-04 "Primary goal removed" er gemt, så SVC-01 "Set default goal" kan reagere. */
data class PrimaryGoalRemovedRecorded(val athlete: Athlete, val event: PrimaryGoalRemoved)

/** Kommandoerne, som atleten udfører fra VIEW-01 "Goals". */
@Service
class ManageGoalsService(
    private val goals: Goals,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-01 "Set primary goal": AGG-01 Goal → EVT-02 "Primary goal set" (US-01). Et nyt primært mål erstatter
     * det gamle, også "Run longer".
     *
     * Plan start er mandagen efter [today], når det første mål sættes, og bevares derefter. Målet skal ligge
     * mindst 28 dage efter Plan start og mindst 28 dage efter det sidste testløb; ellers afvises CMD-01 med
     * begrundelsen, og intet gemmes.
     */
    fun setPrimaryGoal(athlete: Athlete, command: SetPrimaryGoal, today: LocalDate = LocalDate.now(clock)) {
        val goal = goals.load(athlete)
        val distance = GoalDistance.PRIMARY_GOAL.firstOrNull { it.name == command.distance }
            ?: throw invalid("Choose the distance of the primary goal: One mile, 5 km, 10 km, Half marathon or a distance in km.")
        val distanceInKm = if (distance == GoalDistance.DISTANCE_IN_KM) {
            command.distanceInKm?.takeIf { it.signum() > 0 }?.let { plain(it) }
                ?: throw invalid("Distance in km is required and must be greater than 0.")
        } else {
            null
        }
        val date = parseDate(command.date) ?: throw invalid("Enter the date of the primary goal.")
        val targetTime = command.targetTime?.let {
            wholeNumberAboveZero(it) ?: throw invalid("Target time must be a whole number of seconds greater than 0.")
        }
        val planStart = goal.planStart ?: today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        if (days(planStart, date) < MIN_DAYS) throw invalid(planTooShort(planStart))
        goal.testRaces.maxByOrNull { it.date }?.let { last ->
            if (days(last.date, date) < MIN_DAYS) throw invalid(lastTestRaceTooClose(last, date))
        }
        goals.append(athlete, goal.version, PrimaryGoalSet.TYPE, PrimaryGoalSet(distance, distanceInKm, date, planStart, targetTime))
    }

    /**
     * CMD-02 "Plan test races": AGG-02 Goal → EVT-03 "Test races planned" (US-02). Kommandoen har alle testløb, så
     * den både tilføjer, flytter og fjerner testløb.
     *
     * Testløb kræver et primært mål. Et testløb er One mile, 5 km, 10 km eller Half marathon og ligger på eller
     * efter Plan start, mindst 28 dage fra det forrige testløb og mindst 28 dage før det primære mål. Et testløb,
     * der er længere end målet, skal ligge mere end 8 uger (56 dage) før målet.
     */
    fun planTestRaces(athlete: Athlete, command: PlanTestRaces) {
        val goal = goals.load(athlete)
        val primaryGoal = goal.primaryGoal ?: throw invalid("Set a primary goal before planning test races.")
        val planStart = checkNotNull(goal.planStart)
        val testRaces = (command.testRaces ?: throw invalid("Test races are missing.")).map { input ->
            val distance = GoalDistance.entries.firstOrNull { it.testRace && it.name == input?.distance }
                ?: throw invalid("A test race is One mile, 5 km, 10 km or Half marathon.")
            val date = parseDate(input?.date) ?: throw invalid("Each test race must have a date.")
            TestRace(distance, date)
        }.sortedBy { it.date }
        testRaces.firstOrNull { it.date < planStart }?.let { throw invalid(beforePlanStart(it, planStart)) }
        testRaces.zipWithNext().firstOrNull { (a, b) -> days(a.date, b.date) < MIN_DAYS }?.let { (a, b) ->
            throw invalid(testRacesTooClose(a, b))
        }
        testRaces.lastOrNull()?.let { last ->
            if (days(last.date, primaryGoal.date) < MIN_DAYS) throw invalid(testRaceTooCloseToGoal(last, primaryGoal.date))
        }
        val goalKm = primaryGoal.km()
        if (goalKm != null) {
            testRaces.firstOrNull { checkNotNull(it.distance.km) > goalKm && days(it.date, primaryGoal.date) <= LAST_WEEKS_DAYS }
                ?.let { throw invalid(longerTestRaceInLastWeeks(it, primaryGoal)) }
        }
        goals.append(athlete, goal.version, TestRacesPlanned.TYPE, TestRacesPlanned(testRaces))
    }

    /**
     * CMD-03 "Remove primary goal": AGG-03 Goal → EVT-04 "Primary goal removed" (US-03). SVC-01 reagerer på EVT-04
     * og sætter "Run longer" med samme dato (CMD-04 → EVT-05). Testløbene bliver. "Run longer" kan ikke fjernes.
     */
    fun removePrimaryGoal(athlete: Athlete) {
        val goal = goals.load(athlete)
        val primaryGoal = goal.primaryGoal ?: throw invalid("There is no primary goal to remove.")
        if (primaryGoal.distance == GoalDistance.RUN_LONGER) {
            throw invalid("Run longer cannot be removed. It is replaced when you set a new primary goal.")
        }
        val event = PrimaryGoalRemoved(primaryGoal.distance, primaryGoal.distanceInKm, primaryGoal.date)
        goals.append(athlete, goal.version, PrimaryGoalRemoved.TYPE, event)
        publisher.publishEvent(PrimaryGoalRemovedRecorded(athlete, event))
    }

    private fun invalid(message: String) = InvalidGoalException(message)

    companion object {
        /** En plan er mindst 4 uger, og der er mindst 28 dage mellem testløb og fra det sidste testløb til målet. */
        const val MIN_DAYS = 28L

        /** De sidste 8 uger før målet (den løbsspecifikke fase og taper). */
        const val LAST_WEEKS_DAYS = 56L

        private val DATE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)

        fun days(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

        /** "Saturday 23 January 2027". */
        fun date(date: LocalDate): String = DATE.format(date)

        /** Distancens navn; en distance i km vises som "7.5 km". */
        fun name(distance: GoalDistance, distanceInKm: BigDecimal?): String =
            if (distance == GoalDistance.DISTANCE_IN_KM && distanceInKm != null) "${plain(distanceInKm).toPlainString()} km" else distance.label

        fun planTooShort(planStart: LocalDate): String =
            "The plan is shorter than 4 weeks: the primary goal must be at least 28 days after Plan start, ${date(planStart)}, " +
                "so on ${date(planStart.plusDays(MIN_DAYS))} or later."

        fun lastTestRaceTooClose(last: TestRace, goalDate: LocalDate): String =
            "The last test race, ${last.distance.label} on ${date(last.date)}, is ${before(last.date, goalDate)} the primary goal on " +
                "${date(goalDate)}. There must be at least 28 days from the last test race to the primary goal. Move or remove the test race first."

        fun beforePlanStart(testRace: TestRace, planStart: LocalDate): String =
            "The test race ${testRace.distance.label} on ${date(testRace.date)} is before Plan start, ${date(planStart)}. " +
                "A test race must be on or after Plan start."

        fun testRacesTooClose(a: TestRace, b: TestRace): String {
            val days = days(a.date, b.date)
            val apart = if (days == 0L) "are on the same day" else "are only $days days apart"
            return "The test races ${a.distance.label} on ${date(a.date)} and ${b.distance.label} on ${date(b.date)} $apart. " +
                "There must be at least 28 days between two test races."
        }

        fun testRaceTooCloseToGoal(testRace: TestRace, goalDate: LocalDate): String =
            "The test race ${testRace.distance.label} on ${date(testRace.date)} is ${before(testRace.date, goalDate)} the primary goal on " +
                "${date(goalDate)}. There must be at least 28 days from the last test race to the primary goal."

        fun longerTestRaceInLastWeeks(testRace: TestRace, goal: PrimaryGoalSet): String =
            "The test race ${testRace.distance.label} on ${date(testRace.date)} is longer than the primary goal, " +
                "${name(goal.distance, goal.distanceInKm)}, and only ${days(testRace.date, goal.date)} days before it. A test race can be " +
                "longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. In the last 8 weeks it is " +
                "the goal distance or shorter, so it also works as race-specific training."

        /** "only 20 days before" eller "not before", når testløbet ligger på eller efter målets dato. */
        private fun before(from: LocalDate, to: LocalDate): String =
            days(from, to).let { if (it > 0) "only $it days before" else "not before" }

        private fun parseDate(value: String?): LocalDate? =
            value?.let { try { LocalDate.parse(it.trim()) } catch (e: DateTimeParseException) { null } }

        private fun wholeNumberAboveZero(value: BigDecimal): Int? =
            value.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }?.let { runCatching { it.intValueExact() }.getOrNull() }

        /** 7.50 → 7.5 og 10 → 10 (ikke 1E+1). */
        private fun plain(value: BigDecimal): BigDecimal = value.stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }
    }
}
