package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import org.springframework.context.event.EventListener
import dk.nextstep.runningcoach.eventstore.EventsAppended
import dk.nextstep.runningcoach.usermanagement.Users
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsentSet
import dk.nextstep.runningcoach.athleteprofile.managehealthdataconsent.HealthDataConsents

/**
 * The predefined athlete's starting values (Feature-001, AGG-01): "The predefined athlete starts with LT HR 169,
 * LT pace 4:29/km, max HR 189 and a weekly distance of 25 km".
 *
 * At startup: if the athlete has no running profile, CMD-01 and CMD-02 are performed, so EVT-02 "LT updated", EVT-05
 * "Athlete zones calculated" (SVC-01 reacts to EVT-02) and EVT-03 "Weekly distance set" are stored. Available days
 * are not set. LT and max HR are health data, so the values are only stored when the athlete has consented to health
 * data (Feature-016) – at startup, or as soon as the consent is given.
 */
@Component
@Profile(Apps.ATHLETE)
class RunningProfileSeed(
    private val profiles: AthleteRunningProfiles,
    private val service: ManageRunningProfileService,
    private val consents: HealthDataConsents,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments) {
        seedIfNoProfile(Athletes.PREDEFINED)
    }

    /** Feature-016 EVT-01 "Health data consent set" for the predefined athlete: the starting values follow the consent. */
    @EventListener
    fun onEventsAppended(appended: EventsAppended) {
        if (appended.streamId == Users.athleteStream(Athletes.PREDEFINED.username) &&
            appended.events.any { it.type == HealthDataConsentSet.TYPE }
        ) {
            seedIfNoProfile(Athletes.PREDEFINED)
        }
    }

    /** Stores the starting values if [athlete] has consented to health data and has no running profile. Returns true if they were stored. */
    fun seedIfNoProfile(athlete: Athlete): Boolean {
        if (!consents.consented(athlete) || profiles.exists(athlete)) return false
        try {
            service.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(ltHr = BigDecimal(LT_HR), ltPace = BigDecimal(LT_PACE), maxHr = BigDecimal(MAX_HR)))
            service.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(WEEKLY_DISTANCE)))
        } catch (e: WrongExpectedVersionException) {
            // Another instance stored the starting values at the same time.
            return false
        }
        log.info("Running profile for {} created with LT HR {}, LT pace {} s/km, max HR {} and {} km/week", athlete.username, LT_HR, LT_PACE, MAX_HR, WEEKLY_DISTANCE)
        return true
    }

    companion object {
        const val LT_HR = 169

        /** 4:29/km. */
        const val LT_PACE = 269
        const val MAX_HR = 189
        const val WEEKLY_DISTANCE = 25
        private val log = LoggerFactory.getLogger(RunningProfileSeed::class.java)
    }
}
