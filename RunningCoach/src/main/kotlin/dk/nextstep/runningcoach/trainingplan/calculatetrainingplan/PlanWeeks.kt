package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import kotlin.math.floor

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * En uge, som CMD-02 "Plan blocks and weeks" har planlagt: blok, fase, rolle og målet for ugevolumen ([targetKm]).
 * [cycle] er blokkens nummer blandt de hele blokke (1 = første blok efter indkøringen); det er "blok" i kolonnen *Ugens
 * rolle* i definitionsfilerne (R-52). Indkøringsuger har [cycle] 0.
 */
data class PlannedWeek(
    val number: Int,
    val block: Int,
    val cycle: Int,
    val phase: Phase,
    val role: WeekRole,
    val targetKm: Int,
) {
    val load: Boolean get() = role == WeekRole.LOAD_1 || role == WeekRole.LOAD_2 || role == WeekRole.LOAD_3
}

/** Resultatet af CMD-02: blokkene med navn og ugerne. */
data class PlannedWeeks(val blocks: List<Block>, val weeks: List<PlannedWeek>)

/**
 * CMD-02 "Plan blocks and weeks" efter Plan-regler.md, afsnit 1–3 (R-01 til R-26): blokke, faser, ugernes roller og
 * ugevolumen. Ren beregning uden tilstand.
 */
object PlanWeeks {

    /**
     * [weeks] uger til og med målugen. [goal] er målets distance ("Run longer" har ingen race-uge, R-16). [startKm] er
     * startvolumen (R-20).
     */
    fun plan(weeks: Int, goal: GoalDistance, startKm: Int): PlannedWeeks {
        require(weeks >= 1) { "En training plan har mindst én uge" }
        val race = goal != GoalDistance.RUN_LONGER
        // R-10/R-13: blokkene tælles baglæns fra målugen; overskydende uger forrest er indkøring.
        val fullBlocks = weeks / PlanRules.WEEKS_PER_BLOCK
        val runIn = weeks % PlanRules.WEEKS_PER_BLOCK
        // R-14 og P-02: skarpningen er de sidste 1 eller 2 blokke. "Run longer" har ingen skarpning (R-16).
        val sharpeningBlocks = when {
            !race -> 0
            weeks >= PlanRules.SHARPENING_TWO_BLOCKS_FROM_WEEKS -> minOf(2, fullBlocks)
            else -> minOf(1, fullBlocks)
        }

        val blocks = mutableListOf<Block>()
        if (runIn > 0) blocks += Block(1, "Indkøring")
        val firstFull = blocks.size + 1
        for (cycle in 1..fullBlocks) {
            val sharpening = cycle > fullBlocks - sharpeningBlocks
            blocks += Block(firstFull + cycle - 1, if (sharpening) "Skarpning mod ${goal.label}" else "Generel fase")
        }

        val roles = buildList {
            repeat(runIn) { add(Triple(1, 0, WeekRole.RUN_IN)) }
            for (cycle in 1..fullBlocks) {
                val block = firstFull + cycle - 1
                add(Triple(block, cycle, WeekRole.LOAD_1))
                add(Triple(block, cycle, WeekRole.LOAD_2))
                add(Triple(block, cycle, WeekRole.LOAD_3))
                // R-12: den sidste blok slutter med race-ugen i stedet for en deload-uge.
                add(Triple(block, cycle, if (race && cycle == fullBlocks) WeekRole.RACE_WEEK else WeekRole.DELOAD))
            }
        }.toMutableList()
        // En plan kortere end én blok: sidste uge er race-ugen.
        if (fullBlocks == 0 && race) roles[roles.lastIndex] = Triple(1, 0, WeekRole.RACE_WEEK)

        val volumes = volumes(roles.map { it.third }, startKm)
        val planned = roles.mapIndexed { i, (block, cycle, role) ->
            val sharpening = cycle > 0 && cycle > fullBlocks - sharpeningBlocks
            PlannedWeek(i + 1, block, cycle, if (sharpening) Phase.SHARPENING else Phase.GENERAL, role, volumes[i])
        }
        return PlannedWeeks(blocks, planned)
    }

    /**
     * R-20 til R-26: første uge har startvolumen; en belastningsuge stiger højst P-10 og aldrig over startvolumen × P-13;
     * en deload-uge er P-12 mindre end belastningsugen før; ugen efter en deload-uge har samme volumen som den sidste
     * belastningsuge; race-ugen er P-14 af den største uge. Indkøringsuger holder startvolumen. Målene rundes ned til hele
     * km, så afrundingen aldrig giver en stigning over P-10.
     */
    private fun volumes(roles: List<WeekRole>, startKm: Int): List<Int> {
        val cap = floor(startKm * PlanRules.MAX_VOLUME_FACTOR).toInt()
        var lastLoad = startKm
        var previous: WeekRole? = null
        var max = 0
        return roles.map { role ->
            val km = when (role) {
                WeekRole.RUN_IN -> startKm
                WeekRole.DELOAD -> floor(lastLoad * (1 - PlanRules.DELOAD_REDUCTION)).toInt()
                WeekRole.RACE_WEEK -> floor(maxOf(max, lastLoad) * PlanRules.RACE_WEEK_SHARE).toInt()
                else -> when (previous) {
                    null, WeekRole.RUN_IN -> startKm
                    WeekRole.DELOAD -> lastLoad
                    else -> minOf(cap, floor(lastLoad * (1 + PlanRules.MAX_WEEKLY_INCREASE)).toInt())
                }
            }
            if (role != WeekRole.DELOAD && role != WeekRole.RACE_WEEK) lastLoad = km
            max = maxOf(max, km)
            previous = role
            km
        }
    }
}
