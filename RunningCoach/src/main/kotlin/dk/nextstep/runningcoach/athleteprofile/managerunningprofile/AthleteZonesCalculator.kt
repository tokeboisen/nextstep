package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Clock
import java.time.LocalDate
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "Athlete zones calculator": reacts to EVT-02 "LT updated" and to the stimulus EVT-07 "LT approved"
 * (Feature-007 EVT-03) and performs CMD-04 "Calculate athlete zones" → EVT-05 "Athlete zones calculated".
 */
@Service
@Profile(Apps.ATHLETE)
class AthleteZonesCalculator(
    private val profiles: AthleteRunningProfiles,
    private val clock: Clock,
) {

    /** EVT-02 "LT updated" → SVC-01 → CMD-04. */
    @EventListener
    fun on(recorded: LtUpdatedRecorded) {
        calculateAthleteZones(recorded.athlete, recorded.event.ltHr, recorded.event.ltPace)
    }

    /**
     * EVT-07 "LT approved" → SVC-01 → CMD-04. Feature-007 "Approve LT after race" calls the method when its EVT-03
     * "LT approved" has been stored, with the approved LT HR and LT pace (Feature-007 CMD-03).
     */
    fun onLtApproved(athlete: Athlete, ltHr: Int, ltPace: Int) {
        calculateAthleteZones(athlete, ltHr, ltPace)
    }

    /**
     * CMD-04 "Calculate athlete zones": AGG-04 Athlete → EVT-05 "Athlete zones calculated". Max HR is AGG-01's
     * Max HR or, without it, the default max HR from the athlete's age today (B9). If someone else writes to the stream
     * at the same time, the profile is read again, so the zones are not lost after a stored EVT-02.
     */
    fun calculateAthleteZones(athlete: Athlete, ltHr: Int, ltPace: Int) {
        repeat(ATTEMPTS) { attempt ->
            val profile = profiles.load(athlete)
            val maxHr = profile.lt?.maxHr ?: AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock)))
            val calculated = AthleteZones.calculate(ltHr, ltPace, maxHr)
            val event = AthleteZonesCalculated(ltHr, ltPace, maxHr, calculated.zones, calculated.hrZones)
            try {
                profiles.append(athlete, profile.version, AthleteZonesCalculated.TYPE, event)
                return
            } catch (e: WrongExpectedVersionException) {
                if (attempt == ATTEMPTS - 1) throw e
            }
        }
    }

    private companion object {
        const val ATTEMPTS = 3
    }
}
