package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtApproved
import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtProposed
import dk.nextstep.runningcoach.athleteprofile.approveltafterrace.LtRejected
import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.DayOfWeek
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * EVT-02 "LT updated" (AGG-01: LT HR, LT Pace, Max HR). [ltPace] er sekunder pr. km. [maxHr] er null, når
 * atleten ikke har angivet max HR, så default max HR bruges (B9). [estimated] er true, når atleten ikke kendte
 * sin LT, og systemet har sat LT HR ud fra max HR og LT pace til 6:00 (CMD-01, resolved question 1).
 */
data class LtUpdated(val ltHr: Int, val ltPace: Int, val maxHr: Int?, val estimated: Boolean) {
    companion object {
        const val TYPE = "LtUpdated"
    }
}

/** EVT-03 "Weekly distance set" (AGG-02: Weekly distance i km). */
data class WeeklyDistanceSet(val weeklyDistance: BigDecimal) {
    companion object {
        const val TYPE = "WeeklyDistanceSet"
    }
}

/** EVT-04 "Available days set" (AGG-03: Available days). En dag, der ikke er med, er ikke tilgængelig. */
data class AvailableDaysSet(val days: List<AvailableDay>) {
    companion object {
        const val TYPE = "AvailableDaysSet"
    }
}

/** Dagens training focus (CMD-03): Recovery, Easy run, Speed, Threshold/tempo eller Long run. */
enum class TrainingFocus {
    RECOVERY,
    EASY_RUN,
    SPEED,
    THRESHOLD_TEMPO,
    LONG_RUN,
    ;

    /** Speed og Threshold/tempo er kvalitetspas, som aldrig ligger på dage i træk (resolved question 6). */
    val quality: Boolean get() = this == SPEED || this == THRESHOLD_TEMPO
}

/**
 * En tilgængelig dag: hovedpasset med sit training focus og evt. ét sekundært pas, et morgenløb i
 * restitutionszonen (B11).
 */
data class AvailableDay(val day: DayOfWeek, val focus: TrainingFocus, val secondarySession: Boolean)

/**
 * EVT-05 "Athlete zones calculated" (AGG-04: Zones med Zone, HR og Pace) og Garmin-zonerne, som CMD-04 sætter
 * ud fra zonerne. [ltHr], [ltPace] og [maxHr] er de værdier, zonerne er beregnet fra; [maxHr] er altid udfyldt,
 * også når det er default max HR.
 */
data class AthleteZonesCalculated(
    val ltHr: Int,
    val ltPace: Int,
    val maxHr: Int,
    val zones: List<Zone>,
    val garminZones: List<GarminZone>,
) {
    companion object {
        const val TYPE = "AthleteZonesCalculated"
    }
}

/**
 * Atletens running profile genopbygget fra streamen `athlete-profile:<username>`. AGG-01 til AGG-04 er samme
 * concept, Athlete i Athlete Profile, og deler derfor stream. Det gør AGG-02 og AGG-03 i Feature-007 "Approve LT after
 * race" også: deres EVT-02 "LT proposed", EVT-03 "LT approved" og EVT-04 "LT rejected" ligger i samme stream.
 */
data class AthleteRunningProfile(
    val version: Long,
    /**
     * Atletens nuværende LT: AGG-01's LT HR, LT Pace og Max HR fra seneste EVT-02 "LT updated" eller, når atleten
     * senere har godkendt en LT efter et løb, LT HR og LT pace fra stimulussen EVT-07 "LT approved" (Feature-007 EVT-03).
     * Max HR bevares ved en godkendelse, og en godkendt LT er ikke estimeret.
     */
    val lt: LtUpdated?,
    /** AGG-02. */
    val weeklyDistance: BigDecimal?,
    /** AGG-03; null, før atleten har sat dem. */
    val availableDays: List<AvailableDay>?,
    /** AGG-04. */
    val zones: AthleteZonesCalculated?,
    /**
     * Feature-007 AGG-02: det seneste LT-forslag (EVT-02 "LT proposed"), som atleten endnu ikke har godkendt (EVT-03)
     * eller afvist (EVT-04); null, når der ikke er noget forslag. Et nyt forslag erstatter et ældre, der venter.
     */
    val ltProposal: LtProposed? = null,
)

/** Athlete running profiles i event store, én stream pr. atlet. */
@Component
class AthleteRunningProfiles(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    fun load(athlete: Athlete): AthleteRunningProfile =
        eventStore.readStream(streamId(athlete)).fold(AthleteRunningProfile(0L, null, null, null, null)) { profile, event ->
            when (event.type) {
                LtUpdated.TYPE -> profile.copy(lt = jsonMapper.readValue(event.data, LtUpdated::class.java))
                WeeklyDistanceSet.TYPE ->
                    profile.copy(weeklyDistance = jsonMapper.readValue(event.data, WeeklyDistanceSet::class.java).weeklyDistance)
                AvailableDaysSet.TYPE ->
                    profile.copy(availableDays = jsonMapper.readValue(event.data, AvailableDaysSet::class.java).days)
                AthleteZonesCalculated.TYPE ->
                    profile.copy(zones = jsonMapper.readValue(event.data, AthleteZonesCalculated::class.java))
                // Feature-007 EVT-02 "LT proposed": LT ændres ikke, før atleten godkender forslaget.
                LtProposed.TYPE -> profile.copy(ltProposal = jsonMapper.readValue(event.data, LtProposed::class.java))
                // Stimulussen EVT-07 "LT approved" (Feature-007 EVT-03): den godkendte LT bliver atletens LT.
                LtApproved.TYPE -> jsonMapper.readValue(event.data, LtApproved::class.java).let { approved ->
                    profile.copy(
                        lt = LtUpdated(approved.ltHr, approved.ltPace, maxHr = profile.lt?.maxHr, estimated = false),
                        ltProposal = null,
                    )
                }
                // Feature-007 EVT-04 "LT rejected": LT bliver, som den er.
                LtRejected.TYPE -> profile.copy(ltProposal = null)
                else -> profile
            }.copy(version = event.version)
        }

    /** Gemmer [event] med typen [type] oven på [expectedVersion]. */
    fun append(athlete: Athlete, expectedVersion: Long, type: String, event: Any) {
        eventStore.append(streamId(athlete), expectedVersion, listOf(NewEvent(type, event)))
    }

    fun exists(athlete: Athlete): Boolean = eventStore.readStream(streamId(athlete)).isNotEmpty()

    companion object {
        fun streamId(athlete: Athlete) = "athlete-profile:${athlete.username}"
    }
}
