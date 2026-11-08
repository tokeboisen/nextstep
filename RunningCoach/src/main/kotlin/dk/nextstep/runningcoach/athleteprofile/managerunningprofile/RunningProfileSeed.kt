package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component

/**
 * Den foruddefinerede atlets startværdier (Feature-001, AGG-01): "The predefined athlete starts with LT HR 169,
 * LT pace 4:29/km, max HR 189 and a weekly distance of 25 km".
 *
 * Ved opstart: har atleten ingen running profile, udføres CMD-01 og CMD-02, så EVT-02 "LT updated", EVT-05
 * "Athlete zones calculated" (SVC-01 reagerer på EVT-02) og EVT-03 "Weekly distance set" gemmes. Available days
 * sættes ikke.
 */
@Component
class RunningProfileSeed(
    private val profiles: AthleteRunningProfiles,
    private val service: ManageRunningProfileService,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments) {
        seedIfNoProfile(Athletes.PREDEFINED)
    }

    /** Gemmer startværdierne, hvis [athlete] ingen running profile har. Returnerer true, hvis de blev gemt. */
    fun seedIfNoProfile(athlete: Athlete): Boolean {
        if (profiles.exists(athlete)) return false
        try {
            service.setLtHrAndLtPace(athlete, SetLtHrAndLtPace(ltHr = BigDecimal(LT_HR), ltPace = BigDecimal(LT_PACE), maxHr = BigDecimal(MAX_HR)))
            service.setCurrentWeeklyDistance(athlete, SetCurrentWeeklyDistance(BigDecimal(WEEKLY_DISTANCE)))
        } catch (e: WrongExpectedVersionException) {
            // En anden instans gemte startværdierne samtidig.
            return false
        }
        log.info("Running profile for {} oprettet med LT HR {}, LT pace {} s/km, max HR {} og {} km/uge", athlete.username, LT_HR, LT_PACE, MAX_HR, WEEKLY_DISTANCE)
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
