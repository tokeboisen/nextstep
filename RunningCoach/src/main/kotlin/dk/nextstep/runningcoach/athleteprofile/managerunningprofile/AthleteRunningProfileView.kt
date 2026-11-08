package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * Det, VIEW-01 "Athlete running profile" viser. [ltPace] og zonernes pace er sekunder pr. km. [ltEstimated] er
 * true, når LT er estimeret, fordi atleten ikke kendte den (vises som estimeret, resolved question 1). [maxHr] er
 * den max HR, zonerne bruger; [maxHrDefault] er true, når det er default max HR (B9). [availableDays] er null,
 * før atleten har sat dem. Zonerne kan ikke redigeres; de kommer fra seneste EVT-05.
 */
data class AthleteRunningProfileView(
    val ltHr: Int?,
    val ltPace: Int?,
    val ltEstimated: Boolean,
    val maxHr: Int?,
    val maxHrDefault: Boolean,
    val weeklyDistance: BigDecimal?,
    val availableDays: List<AvailableDay>?,
    val zones: List<ZoneView>,
    val garminZones: List<GarminZone>,
)

/** En zone med reglens procenter af LT HR ([ltHrPercent] er null for zoner uden puls). */
data class ZoneView(val zone: ZoneName, val ltHrPercent: LtHrPercent?, val hr: HrRange?, val pace: PaceRange?)

@Service
class AthleteRunningProfileViews(
    private val profiles: AthleteRunningProfiles,
    private val clock: Clock,
) {

    fun view(athlete: Athlete): AthleteRunningProfileView {
        val profile = profiles.load(athlete)
        val zones = profile.zones
        return AthleteRunningProfileView(
            ltHr = profile.lt?.ltHr,
            ltPace = profile.lt?.ltPace,
            ltEstimated = profile.lt?.estimated ?: false,
            maxHr = profile.lt?.maxHr ?: zones?.maxHr ?: AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock))),
            maxHrDefault = profile.lt?.maxHr == null,
            weeklyDistance = profile.weeklyDistance,
            availableDays = profile.availableDays,
            zones = zones?.zones.orEmpty().map { ZoneView(it.zone, it.hr?.let { _ -> AthleteZones.LT_HR_PERCENT[it.zone] }, it.hr, it.pace) },
            garminZones = zones?.garminZones.orEmpty(),
        )
    }
}
