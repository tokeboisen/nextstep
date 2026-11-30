package dk.nextstep.runningcoach.athleteprofile.managegoals

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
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
 * A Command is rejected because the data breaks a rule in Feature-006. [message] is the reason that VIEW-01 shows
 * the athlete, and is therefore in English.
 */
class InvalidGoalException(message: String) : RuntimeException(message)

/**
 * Body for CMD-01 "Set primary goal". [distance] is the name of a [GoalDistance] (not "Run longer");
 * [distanceInKm] is only used with `DISTANCE_IN_KM`. [date] is the ISO date (YYYY-MM-DD). [targetTime] is optional and in
 * seconds. The fields are taken as text and decimals, so invalid values can be rejected with a reason.
 */
data class SetPrimaryGoal(
    val distance: String? = null,
    val distanceInKm: BigDecimal? = null,
    val date: String? = null,
    val targetTime: BigDecimal? = null,
)

/** Body for CMD-02 "Plan test races": all planned test races; a test race that is not included has been removed. */
data class PlanTestRaces(val testRaces: List<TestRaceInput?>? = null)

data class TestRaceInput(val distance: String? = null, val date: String? = null)

/** Body for CMD-05 "Set plan start": [planStart] is the ISO date (YYYY-MM-DD) of a Monday. */
data class SetPlanStart(val planStart: String? = null)

/** Published when EVT-04 "Primary goal removed" has been stored, so SVC-01 "Set default goal" can react. */
data class PrimaryGoalRemovedRecorded(val athlete: Athlete, val event: PrimaryGoalRemoved)

/** The commands the athlete performs from VIEW-01 "Goals". */
@Service
@Profile(Apps.ATHLETE)
class ManageGoalsService(
    private val goals: Goals,
    private val publisher: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * CMD-01 "Set primary goal": AGG-01 Goal → EVT-02 "Primary goal set" (US-01). A new primary goal replaces
     * the old one, also "Run longer".
     *
     * Plan start is the Monday after [today] when the first goal is set, unless CMD-05 has set it, and is kept after that. The goal must be
     * at least 28 days after Plan start and at least 28 days after the last test race; otherwise CMD-01 is rejected with
     * the reason, and nothing is stored.
     */
    fun setPrimaryGoal(athlete: Athlete, command: SetPrimaryGoal, today: LocalDate = LocalDate.now(clock)) {
        val goal = goals.load(athlete)
        val distance = GoalDistance.PRIMARY_GOAL.firstOrNull { it.name == command.distance }
            ?: throw invalid("Choose the distance of the primary goal: One mile, 5 km, 10 km, Half marathon, Marathon or a distance in km.")
        val distanceInKm = if (distance == GoalDistance.DISTANCE_IN_KM) {
            command.distanceInKm?.takeIf { wholeKm(it) }?.let { plain(it) }
                ?: throw invalid(DISTANCE_IN_KM)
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
     * CMD-02 "Plan test races": AGG-02 Goal → EVT-03 "Test races planned" (US-02). The command has all test races, so
     * it adds, moves and removes test races.
     *
     * Test races require a primary goal. A test race is One mile, 5 km, 10 km or Half marathon and is on or
     * after Plan start, at least 28 days from the previous test race and at least 28 days before the primary goal. A test
     * race that is longer than the goal must be more than 8 weeks (56 days) before the goal.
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
     * CMD-03 "Remove primary goal": AGG-03 Goal → EVT-04 "Primary goal removed" (US-03). SVC-01 reacts to EVT-04
     * and sets "Run longer" with the same date (CMD-04 → EVT-05). The test races stay. "Run longer" cannot be removed.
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

    /**
     * CMD-05 "Set plan start": AGG-04 Goal → EVT-06 "Plan start set" (US-04). Plan start is a Monday on or after [today].
     * With a primary goal the goal must still be at least 28 days after Plan start, and no test race may be before it;
     * otherwise CMD-05 is rejected with the reason. Without a primary goal, Plan start is used when the first goal is set.
     */
    fun setPlanStart(athlete: Athlete, command: SetPlanStart, today: LocalDate = LocalDate.now(clock)) {
        val goal = goals.load(athlete)
        val planStart = parseDate(command.planStart) ?: throw invalid("Enter the date of Plan start.")
        if (planStart.dayOfWeek != DayOfWeek.MONDAY || planStart < today) throw invalid(planStartNotMonday(planStart))
        goal.primaryGoal?.let { if (days(planStart, it.date) < MIN_DAYS) throw invalid(planStartTooLate(planStart, it.date)) }
        goal.testRaces.minByOrNull { it.date }?.let { if (it.date < planStart) throw invalid(beforePlanStart(it, planStart)) }
        goals.append(athlete, goal.version, PlanStartSet.TYPE, PlanStartSet(planStart))
    }

    private fun invalid(message: String) = InvalidGoalException(message)

    companion object {
        /** A plan is at least 4 weeks, and there are at least 28 days between test races and from the last test race to the goal. */
        const val MIN_DAYS = 28L

        /** The last 8 weeks before the goal (the race-specific phase and taper). */
        const val LAST_WEEKS_DAYS = 56L

        private val DATE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)

        fun days(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

        /** "Saturday 23 January 2027". */
        fun date(date: LocalDate): String = DATE.format(date)

        /** The distance's name; a distance in km is shown as "7.5 km". */
        fun name(distance: GoalDistance, distanceInKm: BigDecimal?): String =
            if (distance == GoalDistance.DISTANCE_IN_KM && distanceInKm != null) "${plain(distanceInKm).toPlainString()} km" else distance.label

        fun planTooShort(planStart: LocalDate): String =
            "The plan is shorter than 4 weeks: the primary goal must be at least 28 days after Plan start, ${date(planStart)}, " +
                "so on ${date(planStart.plusDays(MIN_DAYS))} or later."

        fun planStartNotMonday(planStart: LocalDate): String =
            "Plan start, ${date(planStart)}, must be a Monday on or after today, because the plan is built in weeks from Monday."

        fun planStartTooLate(planStart: LocalDate, goalDate: LocalDate): String =
            "The plan is shorter than 4 weeks: Plan start, ${date(planStart)}, must be at least 28 days before the primary goal on " +
                "${date(goalDate)}, so on ${date(goalDate.minusDays(MIN_DAYS))} or earlier. Move the primary goal first."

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

        /** "only 20 days before" or "not before" when the test race is on or after the goal's date. */
        private fun before(from: LocalDate, to: LocalDate): String =
            days(from, to).let { if (it > 0) "only $it days before" else "not before" }

        private fun parseDate(value: String?): LocalDate? =
            value?.let { try { LocalDate.parse(it.trim()) } catch (e: DateTimeParseException) { null } }

        /** The reason when a distance in km is not a whole number of km from 1 to 100. */
        const val DISTANCE_IN_KM = "Distance in km is required and must be a whole number of km from 1 to 100."

        private fun wholeKm(value: BigDecimal): Boolean =
            value.stripTrailingZeros().scale() <= 0 && runCatching { value.intValueExact() in GoalDistance.DISTANCE_IN_KM_RANGE }.getOrDefault(false)

        private fun wholeNumberAboveZero(value: BigDecimal): Int? =
            value.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }?.let { runCatching { it.intValueExact() }.getOrNull() }

        /** 7.50 → 7.5 and 10 → 10 (not 1E+1). */
        private fun plain(value: BigDecimal): BigDecimal = value.stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }
    }
}
