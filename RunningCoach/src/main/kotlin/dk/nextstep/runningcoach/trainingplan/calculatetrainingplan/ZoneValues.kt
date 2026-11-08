package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZones
import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.Zone

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * Zones with the values they are calculated from (Feature-002 AGG-04 and EVT-05 "Athlete zones calculated"). [ltPace] is
 * seconds per km.
 */
data class ZoneValues(val ltHr: Int, val ltPace: Int, val maxHr: Int, val zones: List<Zone>) {
    companion object {
        /** The zones for LT HR, LT pace and max HR following the rules in Feature-002 (CMD-04). */
        fun of(ltHr: Int, ltPace: Int, maxHr: Int) = ZoneValues(ltHr, ltPace, maxHr, AthleteZones.calculate(ltHr, ltPace, maxHr).zones)
    }
}
