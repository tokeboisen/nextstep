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
 * Hvilke Garmin activities der er valgt (AGG-03): "A Garmin activity that has already been chosen is not shown in the list
 * and cannot be chosen; its Garmin activity ID marks it as chosen." En aktivitet er valgt, så længe en workout har den som
 * Completed activity (EVT-04 uden et senere EVT-03), så CMD-02 gør den ledig igen.
 */
@Component
class ChosenGarminActivities(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
    private val jdbcClient: JdbcClient,
    transactionManager: PlatformTransactionManager,
) {
    private val transactionTemplate = TransactionTemplate(transactionManager)

    /** De af [garminActivityIds], som en workout har som Completed activity. */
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

    /** Udfører [block] i én transaktion med en lås på Garmin-aktiviteten, så kun én workout ad gangen kan vælge den. */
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

/** Hvad Garmin-listen viser: aktiviteterne, "Connect Garmin again" eller at Garmin Connect ikke kunne nås. */
enum class GarminListStatus {
    /** Atletens løb fra de seneste 7 dage, som ikke er valgt (listen kan være tom). */
    ACTIVITIES,

    /** Garmin Connect er ikke forbundet, nøglen er udløbet, eller Garmin afviser den (Feature-008). */
    CONNECT_GARMIN_AGAIN,

    /** Garmin Connect kunne ikke nås. */
    UNAVAILABLE,
}

/** En række i Garmin-listen: dato og tid, navn, type, distance (km), varighed (sekunder) og average pace (sekunder pr. km). */
data class GarminActivityRow(
    val garminActivityId: Long,
    val start: LocalDateTime?,
    val name: String?,
    val activityType: String?,
    val distance: BigDecimal?,
    val duration: Long?,
    val averagePace: Int?,
)

/** Garmin-listen i VIEW-01: løbene fra [from] til og med [to], nyeste først. */
data class GarminActivitiesView(val status: GarminListStatus, val from: LocalDate, val to: LocalDate, val activities: List<GarminActivityRow>)

/**
 * Garmin-listen, som atleten vælger fra, når en workout completes (VIEW-01, CMD-03): "The Garmin list shows the athlete's
 * activities from Garmin Connect from the last 7 days that are runs … sorted by date and time, newest first", uden de
 * aktiviteter, der allerede er valgt.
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
            log.warn("Garmin-listen kunne ikke hentes for {}: {}", athlete.username, e.message)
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
        /** "The last 7 days": i dag og de 6 dage før. */
        const val DAYS = 7L

        fun from(today: LocalDate): LocalDate = today.minusDays(DAYS - 1)

        private val log = LoggerFactory.getLogger(GarminActivityList::class.java)
    }
}

/**
 * Garmin-listen til VIEW-01 for den atlet, der er logget ind. `date` er dagens dato hos atleten, som i training planen;
 * uden `date` bruges serverens dato.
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
