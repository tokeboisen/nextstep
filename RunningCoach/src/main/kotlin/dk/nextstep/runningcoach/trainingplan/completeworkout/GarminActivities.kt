package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.athleteprofile.managegarminconnectaccount.GarminConnectAccounts
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.garminconnect.GarminConnect
import dk.nextstep.runningcoach.garminconnect.GarminKeyRejectedException
import dk.nextstep.runningcoach.garminconnect.GarminUnavailableException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.security.Principal
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import org.slf4j.LoggerFactory
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper

/**
 * Which Garmin activities have been chosen (AGG-03): "A Garmin activity that has already been chosen is not shown in the
 * list and cannot be chosen; its Garmin activity ID marks it as chosen." An activity is chosen as long as a workout has it
 * as its Completed activity (EVT-04 without a later EVT-03), so CMD-02 makes it available again.
 */
@Component
class ChosenGarminActivities(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
    private val jdbcClient: JdbcClient,
    transactionManager: PlatformTransactionManager,
) {
    private val transactionTemplate = TransactionTemplate(transactionManager)

    /** Those of [garminActivityIds] that a workout has as its Completed activity. */
    fun chosen(garminActivityIds: Collection<Long>): Set<Long> {
        val events = eventStore.eventsOfTypeWithValue(WorkoutCompletedWithGarminActivity.TYPE, PATH, garminActivityIds.map(Long::toString))
        if (events.isEmpty()) return emptySet()
        return eventStore.readStreams(events.map { it.streamId }.distinct())
            .mapNotNull { (streamId, streamEvents) ->
                WorkoutCompletion.from(streamId.removePrefix(WorkoutCompletion.STREAM_PREFIX), streamEvents, jsonMapper).garminActivity?.garminActivityId
            }
            .filter { it in garminActivityIds }
            .toSet()
    }

    /** Runs [block] in one transaction with a lock on the Garmin activity, so only one workout at a time can choose it. */
    fun whileLocked(garminActivityId: Long, block: () -> Unit) {
        transactionTemplate.executeWithoutResult {
            jdbcClient.sql("SELECT pg_advisory_xact_lock(hashtextextended(:lock, 0))")
                .param("lock", "garmin-activity:$garminActivityId")
                .query(RowCallbackHandler { })
            block()
        }
    }

    private companion object {
        val PATH = listOf("completedActivity", "garminActivityId")
    }
}

/** What the Garmin list shows: the activities, "Connect Garmin again" or that Garmin Connect could not be reached. */
enum class GarminListStatus {
    /** The athlete's runs from the last 7 days that have not been chosen (the list can be empty). */
    ACTIVITIES,

    /** Garmin Connect is not connected, the key has expired, or Garmin rejects it (Feature-008). */
    CONNECT_GARMIN_AGAIN,

    /** Garmin Connect could not be reached. */
    UNAVAILABLE,
}

/** A row in the Garmin list: date and time, name, type, distance (km), duration (seconds) and average pace (seconds per km). */
data class GarminActivityRow(
    val garminActivityId: Long,
    val start: LocalDateTime?,
    val name: String?,
    val activityType: String?,
    val distance: BigDecimal?,
    val duration: Long?,
    val averagePace: Int?,
)

/** The Garmin list in VIEW-01: the runs from [from] up to and including [to], newest first. */
data class GarminActivitiesView(val status: GarminListStatus, val from: LocalDate, val to: LocalDate, val activities: List<GarminActivityRow>)

/**
 * The Garmin list the athlete chooses from when a workout is completed (VIEW-01, CMD-03): "The Garmin list shows the
 * athlete's activities from Garmin Connect from the last 7 days that are runs … sorted by date and time, newest first",
 * without the activities that have already been chosen.
 */
@Service
class GarminActivityList(
    private val garminConnect: GarminConnect,
    private val garminConnectAccounts: GarminConnectAccounts,
    private val chosenGarminActivities: ChosenGarminActivities,
) {

    fun view(athlete: Athlete, today: LocalDate): GarminActivitiesView {
        val from = from(today)
        fun status(status: GarminListStatus) = GarminActivitiesView(status, from, today, emptyList())
        val key = garminConnectAccounts.connectedKey(athlete, today) ?: return status(GarminListStatus.CONNECT_GARMIN_AGAIN)
        val activities = try {
            garminConnect.activities(key, from, today)
        } catch (e: GarminKeyRejectedException) {
            return status(GarminListStatus.CONNECT_GARMIN_AGAIN)
        } catch (e: GarminUnavailableException) {
            log.warn("The Garmin list could not be fetched for {}: {}", athlete.username, e.message)
            return status(GarminListStatus.UNAVAILABLE)
        }
        val runs = activities.filter { it.running && it.start?.toLocalDate()?.let { date -> date in from..today } == true }
        val chosen = chosenGarminActivities.chosen(runs.map { it.id })
        return GarminActivitiesView(
            GarminListStatus.ACTIVITIES,
            from,
            today,
            runs.filter { it.id !in chosen }
                .sortedByDescending { it.start }
                .map { GarminActivityRow(it.id, it.start, it.name, it.activityType, it.distance, it.duration, it.averagePace) },
        )
    }

    companion object {
        /** "The last 7 days": today and the 6 days before. */
        const val DAYS = 7L

        fun from(today: LocalDate): LocalDate = today.minusDays(DAYS - 1)

        private val log = LoggerFactory.getLogger(GarminActivityList::class.java)
    }
}

/**
 * The Garmin list for VIEW-01 for the athlete who is logged in. `date` is today's date for the athlete, as in the training
 * plan; without `date` the server's date is used.
 */
@RestController
class GarminActivitiesController(
    private val athletes: Athletes,
    private val list: GarminActivityList,
    private val clock: Clock,
) {

    @GetMapping("/api/garmin-activities")
    fun garminActivities(principal: Principal, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?): GarminActivitiesView {
        val athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
        return list.view(athlete, date ?: LocalDate.now(clock))
    }
}
