package dk.nextstep.runningcoach.athleteprofile.managerunningprofile

import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.usermanagement.Athlete
import java.time.Clock
import java.time.LocalDate
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * SVC-01 "Athlete zones calculator": reagerer på EVT-02 "LT updated" og på stimulussen EVT-07 "LT approved"
 * (Feature-007 EVT-03) og udfører CMD-04 "Calculate athlete zones" → EVT-05 "Athlete zones calculated".
 */
@Service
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
     * EVT-07 "LT approved" → SVC-01 → CMD-04. Feature-007 "Approve LT after race" kalder metoden, når dens EVT-03
     * "LT approved" er gemt, med den godkendte LT HR og LT pace (Feature-007 CMD-03).
     */
    fun onLtApproved(athlete: Athlete, ltHr: Int, ltPace: Int) {
        calculateAthleteZones(athlete, ltHr, ltPace)
    }

    /**
     * CMD-04 "Calculate athlete zones": AGG-04 Athlete → EVT-05 "Athlete zones calculated". Max HR er AGG-01's
     * Max HR eller, uden den, default max HR ud fra atletens alder i dag (B9). Skriver en anden til streamen
     * samtidig, læses profilen igen, så zonerne ikke går tabt efter et gemt EVT-02.
     */
    fun calculateAthleteZones(athlete: Athlete, ltHr: Int, ltPace: Int) {
        repeat(ATTEMPTS) { attempt ->
            val profile = profiles.load(athlete)
            val maxHr = profile.lt?.maxHr ?: AthleteZones.defaultMaxHr(athlete.age(LocalDate.now(clock)))
            val calculated = AthleteZones.calculate(ltHr, ltPace, maxHr)
            val event = AthleteZonesCalculated(ltHr, ltPace, maxHr, calculated.zones, calculated.garminZones)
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
