package dk.nextstep.runningcoach.garminconnect

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

// EXT-01 "Garmin Connect" i Feature-004 "Complete workout" og Feature-008 "Manage Garmin Connect Account": Garmin Connect
// Personal API, som kun kan læse (atletens aktiviteter, de workouts, der er udført i dem, og pulszonerne).
//
// Pakken er anti-corruption layer'et, som Feature-008 SVC-02/SVC-03 "Garmin Connect Service" beskriver: interfacet
// GarminConnect og typerne her er det, resten af appen ser. Garmins JSON, stier og fejlkoder bliver i HttpGarminConnect.

/**
 * En Garmin Connect Personal API key i klartekst. Den må aldrig logges eller vises, så [toString] skjuler den, og
 * klassen er ikke en data class.
 */
class GarminApiKey(val value: String) {
    override fun toString(): String = "GarminApiKey(***)"
}

/** Garmin afviste nøglen, f.eks. fordi den er forkert, udløbet eller slettet på Garmin Connect Web. */
class GarminKeyRejectedException : RuntimeException("Garmin Connect afviste nøglen")

/** Garmin Connect kunne ikke nås eller svarede med en fejl, der ikke handler om nøglen. Beskeden indeholder aldrig nøglen. */
class GarminUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Et interval i en aktivitet, som Garmin opsummerer det (f.eks. alle "Run"-intervaller i en intervaltræning samlet). */
enum class IntervalKind { WARM_UP, RUN, RECOVERY, REST, COOL_DOWN }

/**
 * En aktivitet fra Garmin Connect med de data, appen bruger. Alle felter undtagen [id] og [running] er null, når Garmin ikke
 * har dem. [distance] er km, [duration] og [movingTime] sekunder, [averagePace] og [ltPace] sekunder pr. km, [cadence]
 * skridt pr. minut. [running] er true for løb og Garmins undertyper af løb (f.eks. treadmill, track og trail).
 *
 * [effort] er atletens egen vurdering af anstrengelsen fra 1 til 10, [feel] atletens vurdering af, hvordan det gik, fra
 * 0 (very weak) til 100 (very strong), og [compliance] Garmins vurdering i procent af, hvor godt workouten blev fulgt.
 * [workoutName] er navnet på den workout, der blev udført i aktiviteten. Listen over aktiviteter har ikke
 * [workoutName], [intervals] og de vurderinger, Garmin kun giver for en enkelt aktivitet.
 */
data class GarminActivity(
    val id: Long,
    val running: Boolean,
    val name: String? = null,
    val activityType: String? = null,
    val start: LocalDateTime? = null,
    val workoutName: String? = null,
    val distance: BigDecimal? = null,
    val duration: Long? = null,
    val movingTime: Long? = null,
    val averagePace: Int? = null,
    val averageHr: Int? = null,
    val maxHr: Int? = null,
    val cadence: Int? = null,
    val trainingLoad: BigDecimal? = null,
    val aerobicEffect: BigDecimal? = null,
    val anaerobicEffect: BigDecimal? = null,
    val effort: Int? = null,
    val feel: Int? = null,
    val compliance: Int? = null,
    val ltHr: Int? = null,
    val ltPace: Int? = null,
    val intervals: List<GarminInterval> = emptyList(),
)

/** Et interval: [count] gentagelser af [kind] med samlet [distance] (km) og [duration] (sekunder). */
data class GarminInterval(
    val kind: IntervalKind,
    val count: Int?,
    val distance: BigDecimal?,
    val duration: Long?,
    val averagePace: Int?,
    val averageHr: Int?,
    val maxHr: Int?,
)

/**
 * Porten til Garmin Connect Personal API. Hver metode tager atletens nøgle; adgangstokenet, som nøglen byttes til, er
 * implementeringens sag. Alle metoder kaster [GarminKeyRejectedException], når Garmin afviser nøglen, og
 * [GarminUnavailableException], når Garmin ikke kan nås.
 */
interface GarminConnect {

    /** Feature-008 CMD-01 "Get userprofile/settings": henter atletens profilindstillinger for at se, at forbindelsen virker. */
    fun getUserProfileSettings(key: GarminApiKey)

    /** Atletens aktiviteter, der starter fra og med [from] til og med [to] (lokal dato), nyeste først. */
    fun activities(key: GarminApiKey, from: LocalDate, to: LocalDate): List<GarminActivity>

    /** Én aktivitet med intervaller og den workout, der er udført i den, eller null, hvis Garmin ikke kender den. */
    fun activity(key: GarminApiKey, id: Long): GarminActivity?
}
