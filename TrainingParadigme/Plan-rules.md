# Plan-rules – rules for the plan engine

**This file contains the exact rules by which the plan engine (Feature-003 "Calculate training plan") builds and recalculates training plans.** *Draft 2026-11-08, not approved.*

*Implemented in Running Coach (Feature-003, version 32) 2026-11-08. The engine always builds the plan by these rules; the earlier 5 km program (5k-2026) was only an example and has been removed from the solution, so it affects neither the rules nor the engine. Open decisions use the proposed values: `P-02` (2 blocks of sharpening from 12 weeks), `P-15` (caps for the long run), `P-50` (80 %). `P-03`, `P-04` and `P-11` (shorter blocks and conservative progression) are not in use until the decision has been made. Without a primary goal, zones, available days and a weekly distance (Feature-002 and Feature-006), no plan is built.*

The training paradigm (Training-Paradigme.md) describes *why* the plan looks the way it does. This file describes *what* the engine does. The definition files (Workouts/Training-*.md) describe *how* each individual workout is run. Feedback-rules.md describes how a completed workout is assessed.

## Conventions
- **Every rule has an ID** (`R-01`, `R-02` …). IDs are never reused. The code and the tests refer to them, just as they refer to the element IDs in the Event Model.
- **No concrete athlete numbers.** Everything is relative to LT pace, LT HR and the athlete's weekly distance. Concrete numbers are in the athlete's running profile (Feature-002) and in Athlete-zones.md.
- **Parameters** are in tables with an ID (`P-01` …), so they can be changed without changing the rules.
- **Paradigm checks** have an ID (`K-01` …) and refer to the section of Training-Paradigme.md they are based on (section 12).
- Values marked *(initial value)* are proposals until they are approved. The requirements in the paradigm and in this file always take precedence over an existing program.
- **Decide** marks a question that must be settled before the rule is final.
- If a rule is changed, this file is updated first and then the code.

## Terms

| Term | Meaning |
|---|---|
| Plan start | The Monday the plan starts: the Monday after the first goal, or the Monday the athlete chooses (Feature-006) |
| Goal week | The week with the goal race. For "Run longer", the week with the goal's date |
| Block | A series of weeks that ends with a deload week or the race week |
| Phase | **General** or **sharpening** (Training-Paradigme.md, Phases). "Run longer" has only the general phase |
| Week role | **Run-in**, **load 1–3**, **deload** or **race week** |
| Quality workout | A workout of type Speed, Threshold, Tempo or Race |
| Distance group | Mile, 5 km, 10 km, Half marathon, Marathon or Ultra (Workouts/Training-Race.md). A distance in whole km belongs to a distance group; a standard distance is its own group |
| Weekly volume | The sum of the week's distances excluding recovery runs, rounded to whole km |
| Start volume | The athlete's weekly distance from the running profile (Feature-002) when the plan is first built. It is locked and only changes with a new Plan start, a new primary goal or a weekly distance the athlete enters (R-20) |
| Calculated weekly distance | The average run km per week of the athlete's latest complete weeks, calculated from the completed workouts (Feature-002, SVC-02) |

## Input

| Input | Source |
|---|---|
| Primary goal: distance and date | Feature-006 |
| Test races: distance and date | Feature-006 |
| Plan start | Feature-006 |
| Zones: LT pace, LT HR, LT1 and max HR | Feature-002 |
| Weekly distance | Feature-002 |
| Available days and their focus | Feature-002 |
| The athlete's age | Feature-001 (date of birth) |
| Injury status | Feature-009 (proposed, does not exist yet) |

## 1. Horizon

- **R-01** The plan runs from Plan start up to and including the goal week.
- **R-02** A plan is at least 4 weeks.

## 2. Blocks and phases

- **R-10** The plan is divided into blocks, counted backwards from the goal week.
- **R-11** A block is `P-01` load weeks followed by one deload week.
- **R-12** The last block ends with the race week instead of a deload week.
- **R-13** If the number of weeks is not a whole number of blocks, the surplus weeks are placed at the start as **run-in** without a deload. Run-in weeks keep the start volume and do not count as load weeks in K-05.
- **R-14** The last block (`P-02` blocks) is **sharpening**. The blocks before it are the **general phase**.
- **R-15** The load weeks in a block have the roles load 1, 2 and 3, in that order.
- **R-16** "Run longer" has no sharpening and no race week. All blocks end with a deload week.
- **R-17** If the athlete is `P-03` years or older, or the injury status is *Returning*, the blocks are `P-04` load weeks + one deload week. *Not in use until open decision 2 has been made; the engine always uses `P-01`.*

| ID | Parameter | Value |
|---|---|---|
| P-01 | Load weeks per block | 3 *(initial value; the paradigm: deload every 3rd–4th week)* |
| P-02 | Number of blocks in sharpening | 2 when the plan is at least 12 weeks, otherwise 1 *(initial value; the paradigm: 6–8 weeks)*. **Decide** |
| P-03 | Age for shorter blocks | 45. **Decide** |
| P-04 | Load weeks per block with shorter blocks | 2 |

## 3. Weekly volume

- **R-20** The first week has the start volume. The start volume is locked when the plan is first built; a calculated weekly distance never changes it. It is set again from the running profile's weekly distance when Plan start or the primary goal changes, or when the athlete enters a weekly distance.
- **R-21** A week is at most `P-10` larger than the largest of the 4 preceding weeks that count in K-03 (+1 km for rounding). If the target from R-20 to R-25 is larger, the limit is used. *`P-11` for athletes covered by R-17 is not in use yet.*
- **R-22** A deload week is `P-12` smaller than the load week before it.
- **R-23** The week after a deload week has the same volume as the last load week before the deload.
- **R-24** Weekly volume is never above start volume × `P-13` and never above the distance's cap (`P-15`).
- **R-25** The race week is `P-14` of the largest week in the plan. The goal race counts.
- **R-26** Volume does not count recovery runs.
- **R-27** *Adaptation:* If the run km of the completed workouts are below `P-16` of the planned volume in each of the latest `P-17` complete weeks, the weeks from next Monday are built as if the start volume were the calculated weekly distance. The plan is never raised because the athlete runs more than planned.

| ID | Parameter | Value |
|---|---|---|
| P-10 | Largest increase per week | 10 % *(initial value)* |
| P-11 | Largest increase per week, conservative | 7 % |
| P-12 | Reduction in a deload week | 20 % *(initial value)* |
| P-13 | Cap relative to start volume | × 1.4 *(initial value)* |
| P-16 | Share of the planned volume below which the plan adapts | 80 % *(initial value)* |
| P-17 | Complete weeks in a row below `P-16` before the plan adapts | 2 *(initial value)* |
| P-14 | Race week volume | 75 % *(initial value)* |

| ID | Distance | Cap for weekly volume | Cap for long run |
|---|---|---|---|
| P-15a | Distance group Mile and 5 km | **Decide** | 14 km. **Decide** |
| P-15b | Distance group 10 km | **Decide** | 16 km. **Decide** |
| P-15c | Distance group Half marathon | **Decide** | 20 km. **Decide** |
| P-15e | Distance group Marathon | **Decide** | 32 km. **Decide** |
| P-15f | Distance group Ultra | **Decide** | 35 km. **Decide** |
| P-15d | Run longer | **Decide** | **Decide** |

## 4. Days of the week

- **R-30** Each weekday has the focus the athlete has chosen in the running profile: Speed, Threshold/Tempo, Long run, Easy, Recovery or no training. **The engine does not choose days.**
- **R-31** At most two quality workouts per week, never on consecutive days (already enforced when the athlete chooses days, Feature-002).
- **R-32** A test race or goal race takes the place of the quality workout on its day. If the day has no quality workout, the week's first quality workout is removed.
- **R-33** The day before a test race or goal race is easy: only an easy run or recovery run, otherwise rest.

## 5. Weekly volume distributed across the days

The distribution happens in this order:

- **R-40** **Quality workouts** get the distance their variant gives, including wrapping (section 7).
- **R-41** **Long run** is `P-20` of weekly volume. It increases by at most 1 km per load week (Training-LongRun.md), is at most the distance's cap (`P-15`), is under 2 hours (K-07) and uses the *Short* variant in deload and run-in weeks.
- **R-42** **The easy days** share the remainder equally, each at least `P-21` and at most as long as the week's long run. Strides and the breaks between them count towards weekly volume. If the remainder cannot be placed, the week becomes smaller than the target, and the plan gets a note.
- **R-43** **Recovery days** are rest or an optional recovery run (Training-Recovery.md) and do not count.
- **R-44** If the remainder is too small for R-42, easy days are removed (Sunday first, then the latest). The long run is only cut when there are no easy days left. Quality workouts are protected (Training-Paradigme.md, Recovery and adaptation: Sunday volume is cut before the long run).

| ID | Parameter | Value |
|---|---|---|
| P-20 | Long run's share of weekly volume | 25–30 % *(initial value; Training-LongRun.md: 25–35 % when rebuilding)* |
| P-21 | Minimum distance for an easy workout | 3 km *(initial value)* |

## 6. Workout selection

- **R-50** A workout has the same type as the day's focus, and it is chosen only from the definition files (Training-*.md).
- **R-51** If a type has several definitions, they are rotated by the week role (the table below).
- **R-52** The variant is chosen from the week role and the block's number, using the *Week role* column in the definition file's table of variants.
- **R-53** If the threshold work (km at threshold and short threshold reps) is above `P-30` of weekly volume, the long reps are run as sub-threshold, and if it is still too much, a shorter variant is chosen (Training-Pyramid.md, Dosing: "run 5′ and 8′ as sub-threshold, or choose a shorter variant"). The dosing is checked again against the week's actual volume. In the race week, 3 × 3′ becomes Tempo 10 min if it is too much. The first weeks of a block (run-in and load 1) and deload weeks are always sub-threshold (Athlete-zones.md).
- **R-54** In sharpening, race-specific workouts for the goal distance are used. **No definitions of race-specific workouts exist yet.** Until they are written, the workouts from the general phase are used, and the rotation continues.

| ID | Parameter | Value |
|---|---|---|
| P-30 | Highest share of threshold work per workout | 10 % (Training-Pyramid.md) |

### Rotation

The table says *which* definition each day uses. *Which variant* is given in the *Week role* column in the definition file's table of variants (R-52).

| Focus | Run-in | Load 1 | Load 2 | Load 3 | Deload | Race week |
|---|---|---|---|---|---|---|
| **Speed** | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 |
| **Threshold/Tempo** | Pyramid | Pyramid | Tempo | 20 × 400 | Pyramid | Pyramid |
| **Long run** | Long run | Long run | Long run | Long run | Long run | – (the goal race) |
| **Easy** | Easy run | Easy run | Easy run | Easy run | Easy run | Easy run |
| **Recovery** | Recovery | Recovery | Recovery | Recovery | Recovery | Recovery |

- **R-55** The first week after a break uses the run-in variants, regardless of the week role.
- **R-56** If the engine finds no variant with the week role, the shortest variant that has a role is used, and the plan gets a note.

The variants per role and block are in the definition files and are initial values. The variants from block 4 onwards are an estimate until they are approved.

## 7. Wrapping: warm-up and cool-down

- **R-60** A quality workout is wrapped according to the table. A definition file can specify its own wrapping, which then takes precedence.
- **R-61** The warm-up is in the easy/long zone, the cool-down in the recovery zone (Athlete-zones.md).

| Type | Warm-up | Strides | Cool-down |
|---|---|---|---|
| Speed | 15 min | – | 10 min |
| Threshold and Tempo | 15 min | – | 10 min |
| Race | As the variant for the distance group (Workouts/Training-Race.md) | As the variant | As the variant |
| Long run, Easy and Recovery | None. Strides are given in the definition | – | None |

All times are *(initial value)*.

## 8. Test races, goal race and recovery

- **R-70** Test races and goal races are built according to Workouts/Training-Race.md, with the variant for the race's distance group.
- **R-73** A goal or test race with a distance in whole km is built for that distance: the race, its expected time and the plan's horizon are for the entered km. Parameters that depend on the distance (`P-15`, recovery and the variant) use its distance group.
- **R-71** After a test race and after the goal race, recovery follows Training-Recovery.md (Dosing): recovery days first, then no quality workout before the day the table specifies. A quality workout before that day becomes the week's first easy run.
- **R-72** The goal race is the plan's last workout. The days after it are rest, and the plan ends with the race week.

## 9. Injury status

*Awaiting Feature-009 "Manage injury status".*

- **R-80** *Healthy*: full plan.
- **R-81** *Niggle*: Speed workouts become easy runs. Threshold and tempo use the shortest variant. Long run and weekly volume do not increase.
- **R-82** *Returning*: The first week is only easy runs and recovery. Volume starts at `P-40` of the week before the injury and then follows R-21 (conservative). Threshold and tempo return before speed. The blocks follow R-17.
- **R-83** *Injured*: All workouts are rest until the status changes.

| ID | Parameter | Value |
|---|---|---|
| P-40 | Start volume when returning to training | 60 %. **Decide** |

## 10. Recalculation

- **R-90** A recalculation starts the next Monday. The current week is not changed.
- **R-90a** When Plan start moves (Feature-006 CMD-05), weeks before the old Plan start are new and are built from the new Plan start, also the current week when Plan start is today. Workouts before the new Plan start are no longer part of the plan.
- **R-91** Exception: A change of injury status recalculates from today.
- **R-92** Completed workouts and workouts before the recalculation are never changed.
- **R-93** With new zones, each step keeps its position within the zone. Heart rate values that are zone limits follow the new limits. Other heart rate values keep their percentage of LT HR.

## 11. Build, check, correct

The engine builds the plan with the rules in sections 1–10, checks it against the paradigm (section 12) and corrects the weeks that fail. **Quality assurance is always held up against Training-Paradigme.md.** The requirements take precedence over any existing program.

- **R-95** After the calculation, the plan is checked against all paradigm checks in section 12.
- **R-96** If a requirement fails, the week is corrected in this order until the requirement is met. After each correction, it is checked again:
  1. Recovery runs are removed
  2. Sunday volume is cut
  3. The long run is cut
  4. The easy days are cut, but not below `P-21`
  5. A quality workout gets a shorter variant
  6. A quality workout becomes an easy run

  The order follows the paradigm: intensity is the biggest risk, and quality workouts are protected (Recovery and adaptation).

  In the engine: K-01 (more than 2 quality workouts or quality workouts on consecutive days) and K-08 (quality workout or long run the day after a long run) are corrected with step 6 or by turning the last long run into an easy run. K-02 is corrected with R-53. K-03 is corrected by removing easy days (Sunday first) and finally turning the latest quality workout into an easy run. K-07 is corrected by cutting the long run. Runs are never moved.
- **R-97** If a requirement still cannot be met, the plan is saved with a warning in the quality report (section 13). A plan is never saved without a report.
- **R-98** If the engine has several legal options (rotation, variant or distribution of volume), the one that meets the most goals is chosen. If there is a tie, the one that changes the least compared to the old plan is chosen (K-27).
- **R-99** The same input always gives the same plan.

## 12. Paradigm checks

Each check has an ID (`K-01` …) and refers to the section of Training-Paradigme.md it is based on. IDs are never reused.

- **Requirements** are the paradigm's safety rules. They must never be broken (R-96, R-97).
- **Goals** are the paradigm's quality principles. They give points when the engine chooses between legal options (R-98).

### Requirements

| ID | Check | The paradigm |
|---|---|---|
| K-01 | At most 2 quality workouts per week in addition to strides, never on consecutive days | Intensity distribution and dosing; core principle 5 |
| K-02 | The threshold and tempo work in a workout is at most `P-30` of weekly volume | Intensity distribution and dosing |
| K-03 | Weekly volume is at most `P-10` above the largest of the 4 preceding weeks (+1 km for rounding). Deload weeks, the race week and weeks with a test race neither count as reference nor are checked: a test race's distance is the athlete's choice, not progression | Core principle 5; Recovery and adaptation |
| K-04 | In a week where a quality workout gets a longer variant, weekly volume does not increase. **Decide:** requirement or goal? Until then, it is assessed as a goal | Core principle 5 |
| K-05 | There is a deload week at least every 4th week (every 3rd with a conservative profile) | Recovery and adaptation |
| K-06 | After a test race and the goal race, recovery follows Training-Recovery.md | Phases: Sharpening and taper; Training-Recovery.md |
| K-07 | The long run has a heart rate below the LT1 ceiling, and the expected time is under 2 hours | Long run |
| K-08 | The day after the long run is neither a quality workout nor a long run | Long run |
| K-09 | Every workout has a definition file, a type that matches the day's focus, and a purpose | Energy systems and workout types; core principle 4 |
| K-10 | Every step has pace and heart rate from the athlete's current zones, never from goal pace | Core principle 3 |
| K-11 | The plan ends with a race week and the goal race as the last workout, unless the goal is "Run longer" | Phases: Sharpening and taper |
| K-12 | Completed workouts and workouts before the start of the recalculation are unchanged (R-92) | – (the plan's integrity) |

### Goals

| ID | Check | Measured as | The paradigm |
|---|---|---|---|
| K-20 | **Diamond:** All systems are trained every week in the general phase | The week has threshold or tempo, speed, long run and strides | Core principle 2; Phases: General phase |
| K-21 | Race pace is introduced early in a low dose | At least one workout with content at race pace per block in the general phase | Phases: General phase |
| K-22 | **From general to specific:** Each race-specific workout resembles the race more than the previous one | In sharpening, each workout of the same definition has longer reps, shorter breaks or more distance at race pace than the previous one, and never a faster pace than race pace | Core principle 1; Phases: Race-specific phase |
| K-23 | Most of the week's km are easy, below LT1 | The share of the week's km below LT1 is at least `P-50` | Intensity distribution and dosing |
| K-24 | **Taper:** Volume down, intensity maintained | The race week has lower volume than the week before and at least one quality workout in a short variant | Phases: Sharpening and taper |
| K-25 | Speed is maintained | Strides at least `P-51` times per week | Phases: Race-specific phase |
| K-26 | Test races also work as race-specific training | A test race in the last 8 weeks before the goal race is not longer than the goal race | Phases: Sharpening and taper |
| K-27 | **Consistency:** A recalculation changes as little as possible | Number of workouts from the start of the recalculation that have changed compared to the old plan | – (not in the paradigm; the plan's stability) |

| ID | Parameter | Value |
|---|---|---|
| P-50 | Minimum share of the week's km below LT1 | **Decide** (e.g. 80 %) |
| P-51 | Minimum number of workouts with strides per week | 2 *(initial value)* |

### Not measured yet

The engine cannot check these parts of the paradigm today. They appear in the quality report as *not measured*, so that it is visible.

| The paradigm | Why |
|---|---|
| The emphasis shifts toward the athlete's weaknesses (Phases: General phase) | Weaknesses are not an input. **Decide** |
| Strength 2 × 20 min/week (Energy systems and workout types) | Strength training is outside the solution (Feature-003). **Decide:** should the paradigm or the solution be changed? |
| The distribution of km across intensities is assessed (Intensity distribution and dosing) | Reported per week (section 13), but only has a limit for the share below LT1 (K-23) |
| Signs of fatigue and overload (Recovery and adaptation) | Requires data from completed workouts (section 14) |

## 13. Quality report

- **R-110** Every plan gets a quality report, which is saved with the plan and shown in the app.
- **R-111** For each check, the report shows *met*, *not met* or *not measured*, which weeks it applies to, and why.
- **R-112** The report shows each correction the engine has made (R-96): week, what was changed, and which check triggered it.
- **R-113** The report shows the distribution of km across zones for each week.
- **R-114** The report shows the engine's notes, e.g. when no variant was found (R-56), or when a requirement could not be met (R-97).

**Requires a change in the model:** AGG-03 Training plan in Feature-003 must have the field `Quality report`.

## 14. Testing and follow-up

Quality assurance is also part of developing the engine:

1. **Every check is a test.** Every `K-ID` has tests, and the tests refer to the ID.
2. **Random input.** A test generates many combinations of number of weeks (4–30), start volume, days, test races and injury status, and requires that **all requirements** (K-01 to K-12) are met in every plan.
3. **Reference plans.** A number of plans the athlete has approved: 10 km in 16 weeks, half marathon, "Run longer", a 4-week plan and return to training after injury. The engine's plan is compared with them within tolerances, and a deviation is shown as a difference that is approved or rejected. If a reference plan itself breaks the paradigm, the reference plan is corrected.
4. **Review during development.** Claude reads the paradigm and generated plans and points out violations that the checks do not catch. A finding becomes either a new check or a correction to the paradigm. This happens only during development, not in the app.
5. **Data from completed workouts.** Missed workouts, heart rate above the zone, and rising heart rate at the same pace (Feature-004 and Garmin) show whether the plans are too hard. This is used to adjust the parameters.

## Open decisions

1. **P-02:** Sharpening of 1 or 2 blocks? Proposal: follow the paradigm (6–8 weeks), i.e. 2 blocks when the plan is at least 12 weeks.
2. **P-03:** At what age are shorter blocks used? Proposal: make the conservative profile a choice in the running profile instead of deriving it from age.
3. **P-13 and P-15:** Cap for weekly volume and long run. Proposal: a field "Max. weekly volume" in the running profile instead of fixed caps per distance.
   **Marathon and Ultra:** The long run is under 2 hours (R-41, K-07), but marathon and ultra plans need longer long runs (and for ultra, back-to-back long runs and time on feet). Decide whether the 2-hour limit is lifted for these groups, and write race-specific definitions (marathon pace, ultra long runs with fuelling and walking) before such plans are built.
4. **P-40:** Start volume when returning to training.
5. **P-50:** Minimum share of the week's km below LT1.
6. **K-04:** Is "volume and intensity do not increase in the same week" a requirement or a goal?
7. **R-54:** Race-specific workouts for 5 km and 10 km must be defined before sharpening can be race-specific. Until then, K-22 is *not met*.
8. **Weaknesses and strength:** Should they be input to the engine, or should the paradigm be changed? (Section 12, Not measured yet.)
