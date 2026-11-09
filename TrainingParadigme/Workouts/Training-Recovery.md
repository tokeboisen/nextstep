# Recovery – definition

**This file is the current definition of recovery days in all programs.**

**Type:** Recovery

## Purpose
- Recovery: give the body time to adapt to quality workouts, long run, tests and races
- Low, optional aerobic volume without extra load
- Protect the quality workouts – recovery is the first thing cut when fatigued

## Usage
- Recovery is a workout type for the **recovery days** in the weekly structure (Athlete.md)
- A recovery day contains **either rest or an optional recovery run in the recovery zone**
- Also used after test races and goal races (see Dosing)
- The **secondary session** on a day with a main workout (Athlete running profile) is always a recovery run
- Not a quality workout; does not count towards the week's running time

## Intensity levels
| Part | Pace | Heart rate | Used for |
|---|---|---|---|
| Rest | – | – | Standard when fatigued, sore or sleeping poorly |
| Recovery run | Recovery zone – never faster because it feels easy | Recovery zone | Optional |

Heart rate controls, not pace. Concrete values are in Athlete-zones.md. If the LT values are revised there, the levels shift accordingly.

## Standard format
- **Rest** – or
- **Optional recovery run: a short time in the recovery zone** without warm-up, cool-down or strides
- Example: 15 min @6:15–6:45, heart rate <130 (values from Athlete-zones.md as of 2026-09-28)

## Variants
| Variant | Content | Used for | Week role |
|---|---|---|---|
| Rest | No running | Fatigue, soreness, the day after a test or race | Deload |
| Short recovery run | ~15 min in the recovery zone | Normal week | Run-in; load 1–3; race week |
| Long recovery run | ~20–25 min in the recovery zone | Established fitness, high weekly volume | – |

*Week role* is used by the plan engine to choose the variant (Plan-rules.md, R-52). "–" means that the engine does not choose the variant by itself. After a test race or goal race, Dosing below applies, regardless of the week role.

## Dosing
After a test race and after the goal race, recovery depends on the race's distance group (Training-Race.md):

| Distance group | Recovery days right after the race | First quality workout at the earliest |
|---|---|---|
| Mile | 1 | Day 3 after the race |
| 5 km | 2 | Day 4 after the race |
| 10 km | 3 | Day 5 after the race |
| Half marathon | 5 | Day 8 after the race |
| Marathon | 7 *(initial value)* | Day 15 after the race *(initial value)* |
| Ultra | 10 *(initial value)* | Day 22 after the race *(initial value)* |

A distance in km follows its distance group, e.g. 12 km as 10 km and 25 km as Half marathon.

- Between the recovery days and the first quality workout there are easy runs
- After the goal race, the plan ends with the recovery period
- When fatigued, recovery runs are cut first, then Sunday volume (see Training-Paradigme.md, Recovery and adaptation)

## Control
- Heart rate controls, not pace; heart rate above the recovery zone → slow down or walk
- If there is soreness, poor sleep or a rising resting HR → rest instead of a recovery run

## Data review
- Heart rate kept in the recovery zone the whole way
- Rising heart rate at the same pace week after week = sign of fatigue → follow the fatigue rules
