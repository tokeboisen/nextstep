package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents
import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import org.springframework.stereotype.Service

/**
 * What VIEW-01 "Athlete running profile" shows. [ltPace] and the zones' pace are seconds per km. [ltEstimated] is
 * true when LT is estimated because the athlete did not know it (shown as estimated, resolved question 1). [maxHr] is
 * the max HR the zones use; [maxHrDefault] is true when it is the default max HR (B9). [availableDays] is null
 * until the athlete has set them. The zones cannot be edited; they come from the latest EVT-05.
 */
data class AthleteRunningProfileView(
    val ltHr: Int?,
    val ltPace: Int?,
    val ltEstimated: Boolean,
    val maxHr: Int?,
    val maxHrDefault: Boolean,
    val weeklyDistance: BigDecimal?,
    /** Whether the weekly distance is entered by the athlete or calculated from the completed workouts (Feature-002 SVC-02). */
    val weeklyDistanceSource: WeeklyDistanceSource?,
    val availableDays: List<AvailableDay>?,
    val zones: List<ZoneView>,
    val hrZones: List<HrZone>,
    /** Feature-016: without consent to health data, LT, max HR and the zones are hidden. */
    val healthDataPaused: Boolean = false,
)

/** A zone with the rule's percentages of LT HR ([ltHrPercent] is null for zones without heart rate). */
data class ZoneView(val zone: ZoneName, val ltHrPercent: LtHrPercent?, val hr: HrRange?, val pace: PaceRange?)

@Service
@Profile(Apps.ATHLETE)
class AthleteRunningProfileViews(
    private val profiles: AthleteRunningProfiles,
    private val clock: Clock,
    private val consents: HealthDataConsents,
) {

    fun view(athlete: Athlete): AthleteRunningProfileView {
        val profile = profiles.load(athlete)
        if (!consents.consented(athlete)) {
            return AthleteRunningProfileView(
                ltHr = null, ltPace = null, ltEstimated = false, maxHr = null, maxHrDefault = false,
                weeklyDistance = profile.weeklyDistance, weeklyDistanceSource = profile.weeklyDistanceSource,
                availableDays = profile.availableDays, zones = emptyList(), hrZones = emptyList(), healthDataPaused = true,
            )
        }
        val zones = profile.zones
        return AthleteRunningProfileView(
            ltHr = profile.lt?.ltHr,
            ltPace = profile.lt?.ltPace,
            ltEstimated = profile.lt?.estimated ?: false,
            maxHr = profile.lt?.maxHr ?: zones?.maxHr ?: AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock))),
            maxHrDefault = profile.lt?.maxHr == null,
            weeklyDistance = profile.weeklyDistance,
            weeklyDistanceSource = profile.weeklyDistanceSource,
            availableDays = profile.availableDays,
            zones = zones?.zones.orEmpty().map { ZoneView(it.zone, it.hr?.let { _ -> AthleteZones.LT_HR_PERCENT[it.zone] }, it.hr, it.pace) },
            hrZones = zones?.hrZones.orEmpty(),
        )
    }
}
