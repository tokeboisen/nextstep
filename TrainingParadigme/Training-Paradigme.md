# Training paradigm

**This file is the overall paradigm that all training plans are structured by.** It builds on RunnersConnect's training philosophy (Jeff Gaudette, *Training Philosophy and Comparison to other popular training programs*) and is adapted to the mile, 5 km and 10 km. The file contains no concrete paces or heart rates; you find those in Athlete-zones.md. How the individual workout types are performed is described in the definition files (Training-*.md).

## Core principles

1. **From general to specific.** Training moves from broad fitness toward the demands of the race as the race gets closer. Each workout in the final phase must resemble the race more than the workout before it.
2. **Diamond, not pyramid.** All energy systems (aerobic base, threshold, speed, speed endurance) are trained at the same time in the general phase. A pure base is not built first, and the base is not rebuilt from scratch every block.
3. **Paces based on current fitness, not goal fitness.** A workout at the wrong pace does not hit the intended system. Paces are calculated from the latest test and LT values and are adjusted when data shows progress.
4. **Every workout has a purpose.** No "junk km". Volume is assessed by its distribution across intensities, not only by the total number of km.
5. **Intensity is the biggest injury risk, not volume.** Fast running stresses muscles, tendons and bones more than easy running. Quality is dosed carefully and is increased ahead of volume only when fitness allows it.
6. **Speed endurance before pure speed.** Pure speed is rarely the limiting factor. The ability to hold race pace for the whole distance is what must be built.
7. **Individualization.** The plan takes into account age, training history, injury history, strengths/weaknesses and tolerance for volume. Standard templates are not used uncritically.

## Energy systems and workout types

| System | Purpose | Workout types | Definition |
|---|---|---|---|
| Aerobic base (below LT1) | Capillarization, fat burning, recovery | Easy, long run, recovery run | Training-EasyRun.md, Training-LongRun.md, Training-Recovery.md, Athlete-zones.md |
| Aerobic threshold / steady | Bridge between easy and threshold | Steady segments, progressive runs (used sparingly) | Athlete-zones.md |
| Lactate threshold (LT2) | Raise the threshold, lactate clearance | Threshold pyramid, 20 × 400 m, tempo runs, cutdowns, alternating tempo | Training-Pyramid.md, Training-20x400.md, Training-Tempo.md |
| VO2max / speed endurance | Hold high speed while fatigued | 10-20-30, 200/300/400 m intervals, race-pace intervals | Training-10-20-30.md, program |
| Neuromuscular speed | Running economy, speed without lactate | Strides, hill sprints, drills | Program |
| Strength | Injury prevention, power | 2 × 20 min/week | 03 Styrkeprogram |

**Only workout types with a definition file may be used in plans.** Workout types in the tables without a definition file (e.g. cutdowns, 200/300/400 m intervals, race-pace intervals) are ideas for future definition files and are not used until they are defined. New workout types get their own definition file (Training-<name>.md) and a type (Speed, Threshold or Tempo).

## Phases

### 1. General phase
- All systems are trained every week: a threshold workout, a speed workout (a workout type of type Speed), strides/hill sprints, long run and strength.
- The emphasis shifts toward the athlete's weaknesses (e.g. more aerobic base after a break, more speed when cadence/economy is low).
- Intervals close to race pace are introduced early in a low dose, so race pace is never unfamiliar.

### 2. Race-specific phase (6–8 weeks)
| Distance | Focus | Typical workouts |
|---|---|---|
| Mile | Speed endurance at race pace, anaerobic capacity | 200/300/400 m @race pace with short breaks, broken mile, 10-20-30 |
| 5 km | Speed endurance at 5K pace | 800–1200 m @5K pace with short jog breaks; the reps get longer, the breaks shorter; a final "hammer" rep |
| 10 km | Threshold + speed endurance at 10K pace | Long threshold workouts, 1–2 km @10K pace, alternating tempo |

- Progression happens by making the workouts more race-like: longer reps, shorter breaks, more total distance at race pace. Not by running faster than race pace.
- Speed is maintained through strides and hill sprints.

### 3. Sharpening and taper
- Volume down, intensity maintained, shorter quality workouts at race pace.
- Threshold in race week is maintenance, not stimulus (see Training-Pyramid.md).
- Test races are placed so that they also work as race-specific training.

## Intensity distribution and dosing
- Most of the week's km are easy, below LT1. Quality makes up a small, targeted share.
- Threshold work per workout ≤ ~10 % of weekly volume (see Training-Pyramid.md).
- At most two quality workouts per week plus strides. Never two quality workouts on consecutive days.
- Plans are assessed on the distribution of km per intensity, not only the total.

## Long run
- The long run is aerobic base for mile/5K/10K: below LT1; heart rate above the easy zone for longer periods is grey zone.
- Duration is limited (the aerobic gain levels off after ~2 hours; longer increases injury risk and recovery time).
- A fast finish or steady segments in the long run can be used in 10K blocks, not in mile blocks.
- **Deviation from RunnersConnect:** RC's steady run the day before the long run (accumulated fatigue) is marathon-specific and is not used. Sunday is easy aerobic volume, not back-to-back.

## Recovery and adaptation
- When fatigued, recovery runs are cut first, then Sunday volume. Quality workouts are protected.
- Deload every 3rd–4th week (shorter variants of quality workouts).
- Athlete aged 48 and rebuilding: conservative progression; flag early signs of overload (rising heart rate at the same pace, poor sleep, sore tendons).
- Workouts from RC templates that are written for experienced runners with high capacity are scaled down in volume and number of repetitions.

## What we adopt and reject from other programs
| Program | Adopt | Reject |
|---|---|---|
| Lydiard / McMillan (pyramid) | Aerobic base as the foundation, long-term development | Sequential build-up, and rebuilding the base every block |
| Hudson | From general to specific, all systems at the same time | Aggressive dosing for non-elite runners |
| Hansons | Long run integrated into weekly volume, specific work prioritized | Paces set from goal pace instead of current fitness |
| Pfitzinger | Structured volume | Threshold early and VO2max late (away from specificity); plan choice based only on km |
| Higdon / standard plans | Simple, clear progression | No periodization or race specificity; the same weekly pattern all the way through |

## Rules for the plan engine
The exact rules and parameters by which the plan engine in Running Coach builds and recalculates plans (blocks, weekly volume, choice of workouts and variants, wrapping and recovery) are in Plan-rules.md. The paradigm here describes the principles behind them.

## Procedure: when Claude builds a new plan
1. Get the current values from Athlete-zones.md and Athlete.md (LT pace, LT HR, latest test, race goal, weekly volume).
2. Set the goal race, date and number of weeks. Split into the general phase and the race-specific phase (6–8 weeks) plus taper.
3. Identify the athlete's weaknesses and decide the weighting in the general phase.
4. Fix the weekly structure: quality workouts (max. 2), long run, easy runs, recovery runs, strides, strength 2 × 20 min. No quality workouts on consecutive days.
5. Choose workout types from the definition files – never self-invented workouts. Speed days: only type Speed. Threshold/tempo days: only type Threshold or Tempo. Long run days: only type Long run. Easy days: only type Easy. Calculate concrete paces from current values.
6. Plan progression toward specificity: each race-specific workout closer to the demands of the race than the previous one.
7. Insert test races and deload weeks; specify adjustment rules (e.g. recalculating interval paces after a test).
8. Check dosing: threshold ≤ ~10 %, distribution of km per intensity, conservative progression for age/rebuilding.
9. Deliver the plan as a complete file with concrete workouts, pace, heart rate and time.
