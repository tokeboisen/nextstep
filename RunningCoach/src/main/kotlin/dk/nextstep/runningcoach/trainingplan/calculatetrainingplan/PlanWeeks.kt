package dk.nextstep.runningcoach.trainingplan.calculatetrainingplan

import dk.nextstep.runningcoach.athleteprofile.managegoals.GoalDistance
import kotlin.math.floor

// Bounded context Training Plan, use case "Calculate training plan": ProducktOwner/features/Feature-003-calculate-training-plan.md

/**
 * A week as CMD-02 "Plan blocks and weeks" has planned it: block, phase, role and the target for weekly volume ([targetKm]).
 * [cycle] is the block's number among the full blocks (1 = the first block after the run-in); it is the "block" in the
 * column *Role of the week* in the definition files (R-52). Run-in weeks have [cycle] 0.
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

/** The result of CMD-02: the blocks with their names, and the weeks. */
data class PlannedWeeks(val blocks: List<Block>, val weeks: List<PlannedWeek>)

/**
 * CMD-02 "Plan blocks and weeks" following Plan-rules.md, sections 1–3 (R-01 to R-26): blocks, phases, the weeks' roles
 * and weekly volume. A pure calculation without state.
 */
object PlanWeeks {

    /**
     * [weeks] weeks up to and including the goal week. [goal] is the goal's distance ("Run longer" has no race week, R-16).
     * [startKm] is the start volume (R-20).
     */
    fun plan(weeks: Int, goal: GoalDistance, startKm: Int): PlannedWeeks {
        require(weeks >= 1) { "A training plan has at least one week" }
        val race = goal != GoalDistance.RUN_LONGER
        // R-10/R-13: the blocks are counted backwards from the goal week; surplus weeks at the front are run-in.
        val fullBlocks = weeks / PlanRules.WEEKS_PER_BLOCK
        val runIn = weeks % PlanRules.WEEKS_PER_BLOCK
        // R-14 and P-02: the sharpening is the last 1 or 2 blocks. "Run longer" has no sharpening (R-16).
        val sharpeningBlocks = when {
            !race -> 0
            weeks >= PlanRules.SHARPENING_TWO_BLOCKS_FROM_WEEKS -> minOf(2, fullBlocks)
            else -> minOf(1, fullBlocks)
        }

        val blocks = mutableListOf<Block>()
        if (runIn > 0) blocks += Block(1, "Run-in")
        val firstFull = blocks.size + 1
        for (cycle in 1..fullBlocks) {
            val sharpening = cycle > fullBlocks - sharpeningBlocks
            blocks += Block(firstFull + cycle - 1, if (sharpening) "Sharpening for ${goal.label}" else "General phase")
        }

        val roles = buildList {
            repeat(runIn) { add(Triple(1, 0, WeekRole.RUN_IN)) }
            for (cycle in 1..fullBlocks) {
                val block = firstFull + cycle - 1
                add(Triple(block, cycle, WeekRole.LOAD_1))
                add(Triple(block, cycle, WeekRole.LOAD_2))
                add(Triple(block, cycle, WeekRole.LOAD_3))
                // R-12: the last block ends with the race week instead of a deload week.
                add(Triple(block, cycle, if (race && cycle == fullBlocks) WeekRole.RACE_WEEK else WeekRole.DELOAD))
            }
        }.toMutableList()
        // A plan shorter than one block: the last week is the race week.
        if (fullBlocks == 0 && race) roles[roles.lastIndex] = Triple(1, 0, WeekRole.RACE_WEEK)

        val volumes = volumes(roles.map { it.third }, startKm)
        val planned = roles.mapIndexed { i, (block, cycle, role) ->
            val sharpening = cycle > 0 && cycle > fullBlocks - sharpeningBlocks
            PlannedWeek(i + 1, block, cycle, if (sharpening) Phase.SHARPENING else Phase.GENERAL, role, volumes[i])
        }
        return PlannedWeeks(blocks, planned)
    }

    /**
     * R-20 to R-26: the first week has the start volume; a load week increases by at most P-10 and never above start
     * volume × P-13; a deload week is P-12 less than the load week before; the week after a deload week has the same volume
     * as the last load week; the race week is P-14 of the largest week. Run-in weeks keep the start volume. The targets are
     * rounded down to whole km, so the rounding never gives an increase above P-10.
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
