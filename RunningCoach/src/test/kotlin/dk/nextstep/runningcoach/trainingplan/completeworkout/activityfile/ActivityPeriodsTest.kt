package dk.nextstep.runningcoach.trainingplan.completeworkout.activityfile

import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind.COOL_DOWN
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind.RECOVERY
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind.REST
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind.RUN
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.StepKind.WARM_UP
import java.time.Instant
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Feature-004 AGG-05 "Completed activity" › Periods: matched to the planned activity steps by workout steps, laps,
// detection from pace per second, or thirds (rule on periods).
class ActivityPeriodsTest {
    private val now: Instant = Instant.parse("2026-11-18T12:00:00Z")

    /** A phase of a synthetic run: [seconds] at [speed] m/s (with a little noise) and [hr]. */
    private data class Phase(val seconds: Int, val speed: Double, val hr: Int)

    private fun run(vararg phases: Phase): List<Second> {
        var t = 0
        return phases.flatMap { phase ->
            List(phase.seconds) {
                val noise = if (phase.speed == 0.0) 0.0 else 0.15 * sin(t * 0.7) + 0.1 * sin(t * 2.3)
                Second(phase.speed + noise, phase.hr, altitudeM = 20.0 + 5 * sin(t / 200.0)).also { t++ }
            }
        }
    }

    private fun fitActivity(run: List<Second>, laps: List<SyntheticLap> = SyntheticRuns.autoLaps(run)) =
        ActivityFiles.read(SyntheticRuns.fit(run, laps = laps), now)

    /** Threshold 5 × 5 min at 4:10/km with 1 min jog recoveries, 15 min warm-up and 10 min cool-down. */
    private fun thresholdPlan(pace: Boolean = true, reps: Int = 5): List<PlannedStep> {
        val steps = ArrayList<PlannedStep>()
        steps += PlannedStep("S1", WARM_UP, 900, null, if (pace) 340..380 else null)
        for (rep in 1..reps) {
            steps += PlannedStep("S2.$rep", RUN, 300, null, if (pace) 245..255 else null)
            if (rep < reps) steps += PlannedStep("S3.$rep", RECOVERY, 60, null, if (pace) 400..440 else null)
        }
        steps += PlannedStep("S4", COOL_DOWN, 600, null, if (pace) 360..400 else null)
        return steps
    }

    private fun thresholdRun(repsRun: Int = 5): List<Second> {
        val phases = ArrayList<Phase>()
        phases += Phase(900, 2.78, 135)
        for (rep in 1..repsRun) {
            phases += Phase(300, 4.0, 165)
            if (rep < 5) phases += Phase(60, 2.3, 150)
        }
        if (repsRun < 5) phases += Phase(300 * (5 - repsRun) + 60 * (4 - repsRun), 2.6, 140)
        phases += Phase(600, 2.6, 140)
        return run(*phases.toTypedArray())
    }

    @Test
    fun `a threshold workout with 1 km auto laps is detected as 5 work periods between warm-up and cool-down`() {
        val activity = fitActivity(thresholdRun())
        val steps = thresholdPlan()
        assertEquals(steps.size, activity.laps.size, "as many auto laps as steps, but they do not follow the steps")

        val (matching, periods) = ActivityPeriods.match(activity, steps)

        assertEquals(PeriodMatching.DETECTED, matching)
        assertEquals(
            listOf(WARM_UP, RUN, RECOVERY, RUN, RECOVERY, RUN, RECOVERY, RUN, RECOVERY, RUN, COOL_DOWN),
            periods.map { it.kind },
        )
        assertEquals(listOf("S1", "S2.1", "S3.1", "S2.2", "S3.2", "S2.3", "S3.3", "S2.4", "S3.4", "S2.5", "S4"), periods.map { it.plannedStepRef })
        val work = periods.filter { it.kind == RUN }
        work.forEachIndexed { i, period ->
            val plannedStart = 900 + i * 360
            assertTrue(abs(period.startOffsetSec - plannedStart) <= 10, "rep ${i + 1} starts at ${period.startOffsetSec}")
            assertTrue(abs(period.durationSec - 300) <= 15, "rep ${i + 1} lasts ${period.durationSec}")
            assertTrue(abs(period.avgPaceSecPerKm!! - 250) <= 6, "rep ${i + 1} pace ${period.avgPaceSecPerKm}")
            assertEquals(165, period.avgHr)
            assertEquals(175, period.cadenceSpm)
            assertEquals(1.18, period.strideLengthM)
            assertEquals(245.0, period.groundContactMs)
            assertEquals(49.8, period.groundContactBalancePct)
            assertEquals(9.5, period.verticalOscillationCm)
            assertEquals(8.12, period.verticalRatioPct)
        }
        assertEquals(activity.durationSec, periods.sumOf { it.durationSec })
        assertEquals(activity.distanceM, periods.sumOf { it.distanceM }, 5.0)
    }

    @Test
    fun `without planned paces, work is found from the spread of the speed`() {
        val (matching, periods) = ActivityPeriods.match(fitActivity(thresholdRun()), thresholdPlan(pace = false))

        assertEquals(PeriodMatching.DETECTED, matching)
        assertEquals(5, periods.count { it.kind == RUN })
    }

    @Test
    fun `a repetition that was not run has no period`() {
        val (matching, periods) = ActivityPeriods.match(fitActivity(thresholdRun(repsRun = 3)), thresholdPlan())

        assertEquals(PeriodMatching.DETECTED, matching)
        assertEquals(listOf("S2.1", "S2.2", "S2.3"), periods.filter { it.kind == RUN }.map { it.plannedStepRef })
        assertEquals(COOL_DOWN, periods.last().kind)
    }

    @Test
    fun `a structured workout on the watch is matched by its workout steps`() {
        // FIT workout steps: 0 warm-up, 1 run, 2 recovery, 3 repeat 3 times, 4 cool-down.
        val run = run(Phase(600, 2.8, 135), Phase(240, 4.2, 168), Phase(90, 0.0, 150), Phase(240, 4.2, 170),
            Phase(90, 0.0, 152), Phase(240, 4.2, 172), Phase(90, 0.0, 154), Phase(300, 2.6, 140))
        val starts = listOf(0, 600, 840, 930, 1170, 1260, 1500, 1590, 1890)
        val indices = listOf(0, 1, 2, 1, 2, 1, 2, 4)
        val laps = indices.mapIndexed { i, index ->
            SyntheticLap(starts[i], starts[i + 1] - starts[i], SyntheticRuns.TRIGGER_MANUAL, workoutStepIndex = index)
        }
        val steps = listOf(
            PlannedStep("S1", WARM_UP, null, null, 340..380),
            PlannedStep("S2.1", RUN, 240, null, 235..245), PlannedStep("S3.1", REST, 90, null, null),
            PlannedStep("S2.2", RUN, 240, null, 235..245), PlannedStep("S3.2", REST, 90, null, null),
            PlannedStep("S2.3", RUN, 240, null, 235..245), PlannedStep("S3.3", REST, 90, null, null),
            PlannedStep("S4", COOL_DOWN, 300, null, null),
        )
        val activity = fitActivity(run, laps)

        val (matching, periods) = ActivityPeriods.match(activity, steps)

        assertEquals(PeriodMatching.WORKOUT_STEPS, matching)
        assertEquals(steps.map { it.ref }, periods.map { it.plannedStepRef })
        assertEquals(steps.map { it.kind }, periods.map { it.kind })
        assertEquals(starts.dropLast(1), periods.map { it.startOffsetSec })
        assertEquals(activity.laps.map { it.distanceM }, periods.map { it.distanceM })
        assertEquals(listOf(168, 170, 172), periods.filter { it.kind == RUN }.map { it.maxHr })
        assertTrue(periods.filter { it.kind == REST }.all { it.avgPaceSecPerKm == null }, "standing still has no pace")
    }

    @Test
    fun `manual laps that follow the steps are matched by order`() {
        val run = run(Phase(610, 2.8, 135), Phase(175, 4.4, 168), Phase(125, 2.3, 150), Phase(182, 4.4, 170),
            Phase(118, 2.3, 150), Phase(300, 2.6, 140))
        val durations = listOf(610, 175, 125, 182, 118, 300)
        val laps = durations.indices.map { i -> SyntheticLap(durations.take(i).sum(), durations[i], SyntheticRuns.TRIGGER_MANUAL) }
        val steps = listOf(
            PlannedStep("S1", WARM_UP, 600, null, null),
            PlannedStep("S2.1", RUN, null, 800, 220..230), PlannedStep("S3.1", RECOVERY, 120, null, null),
            PlannedStep("S2.2", RUN, null, 800, 220..230), PlannedStep("S3.2", RECOVERY, 120, null, null),
            PlannedStep("S4", COOL_DOWN, null, null, null),
        )

        val (matching, periods) = ActivityPeriods.match(fitActivity(run, laps), steps)

        assertEquals(PeriodMatching.LAPS, matching)
        assertEquals(steps.map { it.ref }, periods.map { it.plannedStepRef })
        assertEquals(durations, periods.map { it.durationSec })
    }

    @Test
    fun `laps that do not follow the steps are not matched by order`() {
        val run = run(Phase(610, 2.8, 135), Phase(175, 4.4, 168), Phase(125, 2.3, 150), Phase(400, 4.4, 170),
            Phase(118, 2.3, 150), Phase(300, 2.6, 140))
        val durations = listOf(610, 175, 125, 400, 118, 300)
        val laps = durations.indices.map { i -> SyntheticLap(durations.take(i).sum(), durations[i], SyntheticRuns.TRIGGER_MANUAL) }
        val steps = listOf(
            PlannedStep("S1", WARM_UP, 600, null, null),
            PlannedStep("S2.1", RUN, 180, null, 220..230), PlannedStep("S3.1", RECOVERY, 120, null, null),
            PlannedStep("S2.2", RUN, 180, null, 220..230), PlannedStep("S3.2", RECOVERY, 120, null, null),
            PlannedStep("S4", COOL_DOWN, null, null, null),
        )

        assertEquals(PeriodMatching.DETECTED, ActivityPeriods.match(fitActivity(run, laps), steps).first)
    }

    @Test
    fun `an easy run is split into thirds by time`() {
        val activity = fitActivity(run(Phase(1800, 2.9, 140)))
        val easy = listOf(PlannedStep("S1", RUN, 1800, null, 360..390))

        for (steps in listOf(easy, emptyList(), listOf(PlannedStep("S1", WARM_UP, 600, null, null), PlannedStep("S2", RUN, 1200, null, null)))) {
            val (matching, periods) = ActivityPeriods.match(activity, steps)

            assertEquals(PeriodMatching.THIRDS, matching)
            assertEquals(listOf(0, 600, 1200), periods.map { it.startOffsetSec })
            assertEquals(listOf(600, 600, 600), periods.map { it.durationSec })
            assertTrue(periods.all { it.kind == null && it.plannedStepRef == null })
            assertTrue(periods.all { abs(it.avgPaceSecPerKm!! - 345) <= 3 }, "pace ${periods.map { it.avgPaceSecPerKm }}")
            assertTrue(periods.all { it.elevationGainM != null && it.elevationLossM != null })
        }
    }

    @Test
    fun `a period without running dynamics or HR leaves them empty`() {
        val tcx = ActivityFiles.read(SyntheticRuns.tcx(run(Phase(900, 3.0, 140))).toByteArray(), now)

        val periods = ActivityPeriods.match(tcx, emptyList()).second

        assertEquals(3, periods.size)
        assertTrue(periods.all { it.cadenceSpm == 172 && it.strideLengthM == null && it.groundContactMs == null && it.verticalRatioPct == null })
    }

    @Test
    fun `a period under 50 m has no pace`() {
        val activity = fitActivity(run(Phase(60, 2.0, 120)))
        val periods = ActivityPeriods.match(activity, emptyList()).second
        assertTrue(periods.all { it.avgPaceSecPerKm == null && it.distanceM < 50 })
    }

    @Test
    fun `samples are downsampled every 10 seconds for the chart`() {
        val activity = fitActivity(run(Phase(600, 3.0, 140), Phase(600, 3.0, 160)))

        val chart = ActivityPeriods.downsample(activity)

        assertEquals(120, chart.size)
        assertEquals((0 until 120).map { it * 10 }, chart.map { it.offsetSec })
        assertEquals(140, chart.first().hr)
        assertEquals(160, chart.last().hr)
        assertEquals(175, chart.first().cadenceSpm)
        assertTrue(chart.all { abs(it.speedMps!! - 3.0) < 0.2 && it.altitudeM != null })
        assertNull(chart.first().strideLengthM)
        assertEquals(60, ActivityPeriods.downsample(activity, everySec = 20).size)
    }
}
