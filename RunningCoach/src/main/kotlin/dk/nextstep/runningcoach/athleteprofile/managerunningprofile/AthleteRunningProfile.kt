package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtApproved
import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtProposed
import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtRejected
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * EVT-02 "LT updated" (AGG-01: LT HR, LT Pace, Max HR). [ltPace] is seconds per km. [maxHr] is null when
 * the athlete has not entered a max HR, so the default max HR is used (B9). [estimated] is true when the athlete did not
 * know their LT, and the system has set LT HR from max HR and LT pace to 6:00 (CMD-01, resolved question 1).
 */
data class LtUpdated(val ltHr: Int, val ltPace: Int, val maxHr: Int?, val estimated: Boolean) {
    companion object {
        const val TYPE = "LtUpdated"
    }
}

/** EVT-03 "Weekly distance set" (AGG-02: Weekly distance in km). */
/**
 * EVT-06 "Weekly distance calculated" (AGG-05 Athlete: Weekly distance and Weekly distance source), recorded by SVC-02
 * "Weekly distance calculator" from the latest [weeks] complete weeks with completed workouts.
 */
data class WeeklyDistanceCalculated(val weeklyDistance: BigDecimal, val weeks: Int) {
    companion object {
        const val TYPE = "WeeklyDistanceCalculated"
    }
}

/** AGG-05's Weekly distance source: entered by the athlete (EVT-03) or calculated from the completed workouts (EVT-06). */
enum class WeeklyDistanceSource { ENTERED, CALCULATED }

data class WeeklyDistanceSet(val weeklyDistance: BigDecimal) {
    companion object {
        const val TYPE = "WeeklyDistanceSet"
    }
}

/** EVT-04 "Available days set" (AGG-03: Available days). A day that is not included is not available. */
data class AvailableDaysSet(val days: List<AvailableDay>) {
    companion object {
        const val TYPE = "AvailableDaysSet"
    }
}

/** The day's training focus (CMD-03): Recovery, Easy run, Speed, Threshold/tempo or Long run. */
enum class TrainingFocus {
    RECOVERY,
    EASY_RUN,
    SPEED,
    THRESHOLD_TEMPO,
    LONG_RUN,
    ;

    /** Speed and Threshold/tempo are quality workouts, which are never on consecutive days (resolved question 6). */
    val quality: Boolean get() = this == SPEED || this == THRESHOLD_TEMPO
}

/**
 * An available day: the primary workout with its training focus and possibly one secondary workout, a recovery run in
 * the recovery zone (B11).
 */
data class AvailableDay(val day: DayOfWeek, val focus: TrainingFocus, val secondarySession: Boolean)

/**
 * EVT-05 "Athlete zones calculated" (AGG-04: Zones with Zone, HR and Pace) and the HR zones that CMD-04 sets
 * from the zones. [ltHr], [ltPace] and [maxHr] are the values the zones are calculated from; [maxHr] is always filled in,
 * also when it is the default max HR.
 */
data class AthleteZonesCalculated(
    val ltHr: Int,
    val ltPace: Int,
    val maxHr: Int,
    val zones: List<Zone>,
    val hrZones: List<HrZone>,
) {
    companion object {
        const val TYPE = "AthleteZonesCalculated"
    }
}

/**
 * The athlete's running profile rebuilt from the stream `athlete-profile:<username>`. AGG-01 to AGG-04 are the same
 * concept, Athlete in Athlete Profile, and therefore share a stream. So do AGG-02 and AGG-03 in Feature-007 "Approve LT
 * after race": their EVT-02 "LT proposed", EVT-03 "LT approved" and EVT-04 "LT rejected" are in the same stream.
 */
data class AthleteRunningProfile(
    val version: Long,
    /**
     * The athlete's current LT: AGG-01's LT HR, LT Pace and Max HR from the latest EVT-02 "LT updated" or, when the athlete
     * has later approved an LT after a race, LT HR and LT pace from the stimulus EVT-07 "LT approved" (Feature-007 EVT-03).
     * Max HR is kept on approval, and an approved LT is not estimated.
     */
    val lt: LtUpdated?,
    /** AGG-02 and AGG-05: the latest weekly distance, entered (EVT-03) or calculated (EVT-06). */
    val weeklyDistance: BigDecimal?,
    /** AGG-03; null until the athlete has set them. */
    val availableDays: List<AvailableDay>?,
    /** AGG-04. */
    val zones: AthleteZonesCalculated?,
    /**
     * Feature-007 AGG-02: the latest LT proposal (EVT-02 "LT proposed") that the athlete has not yet approved (EVT-03)
     * or rejected (EVT-04); null when there is no proposal. A new proposal replaces an older one that is waiting.
     */
    val ltProposal: LtProposed? = null,
    /** AGG-05 Weekly distance source; null without a weekly distance. */
    val weeklyDistanceSource: WeeklyDistanceSource? = null,
    /** When the athlete last entered a weekly distance (EVT-03); the calculation only uses weeks after it. */
    val weeklyDistanceEnteredAt: Instant? = null,
)

/** Athlete running profiles in the event store, one stream per athlete. */
@Component
class AthleteRunningProfiles(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(athlete: Athlete): AthleteRunningProfile =
        eventStore.readStream(streamId(athlete)).fold(AthleteRunningProfile(0L, null, null, null, null)) { profile, event ->
            when (event.type) {
                LtUpdated.TYPE -> profile.copy(lt = jsonMapper.readValue(event.data, LtUpdated::class.java))
                WeeklyDistanceSet.TYPE -> profile.copy(
                    weeklyDistance = jsonMapper.readValue(event.data, WeeklyDistanceSet::class.java).weeklyDistance,
                    weeklyDistanceSource = WeeklyDistanceSource.ENTERED,
                    weeklyDistanceEnteredAt = event.recordedAt,
                )
                WeeklyDistanceCalculated.TYPE -> profile.copy(
                    weeklyDistance = jsonMapper.readValue(event.data, WeeklyDistanceCalculated::class.java).weeklyDistance,
                    weeklyDistanceSource = WeeklyDistanceSource.CALCULATED,
                )
                AvailableDaysSet.TYPE ->
                    profile.copy(availableDays = jsonMapper.readValue(event.data, AvailableDaysSet::class.java).days)
                AthleteZonesCalculated.TYPE ->
                    profile.copy(zones = jsonMapper.readValue(event.data, AthleteZonesCalculated::class.java))
                // Feature-007 EVT-02 "LT proposed": LT does not change until the athlete approves the proposal.
                LtProposed.TYPE -> profile.copy(ltProposal = jsonMapper.readValue(event.data, LtProposed::class.java))
                // The stimulus EVT-07 "LT approved" (Feature-007 EVT-03): the approved LT becomes the athlete's LT.
                LtApproved.TYPE -> jsonMapper.readValue(event.data, LtApproved::class.java).let { approved ->
                    profile.copy(
                        lt = LtUpdated(approved.ltHr, approved.ltPace, maxHr = profile.lt?.maxHr, estimated = false),
                        ltProposal = null,
                    )
                }
                // Feature-007 EVT-04 "LT rejected": LT stays as it is.
                LtRejected.TYPE -> profile.copy(ltProposal = null)
                else -> profile
            }.copy(version = event.version)
        }

    /** Stores [event] with the type [type] on top of [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    fun exists(athlete: Athlete): Boolean = eventStore.readStream(streamId(athlete)).isNotEmpty()

    companion object {
        fun streamId(athlete: Athlete) = "athlete-profile:${athlete.username}"
    }
}
