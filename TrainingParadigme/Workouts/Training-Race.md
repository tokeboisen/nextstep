# Race – definition

**This file is the current definition of all races in all programs: test races and goal races over one mile, 5 km, 10 km, half marathon, marathon and a distance in whole km up to 100 km (ultra).** *Draft 2026-11-09, not approved.*

**Type:** Race

## Purpose
- Run as fast as possible over the chosen distance
- Measure current fitness and provide a basis for an LT proposal (Feature-007), so paces follow current fitness and not goal fitness (see Training-Paradigme.md, core principle 3)
- As a test race: work as race-specific training during the plan (see Training-Paradigme.md, Sharpening and taper)

## Usage
- Used for **every test race and goal race** that the athlete has planned in their goals (Feature-006). There is no other definition for races or tests
- A race takes the place of the week's quality workout. The day before is easy or rest, and the day after follows Training-Recovery.md (Dosing)
- The goal race is in the race week and is the plan's last workout
- A test race that is longer than the goal race is only placed more than 8 weeks before the goal race (Feature-006)
- Run as an official race, parkrun, on a track or on a flat, measured route

## Distances and distance groups
| Distance | Length | Distance group |
|---|---|---|
| One mile | 1.609 km | Mile |
| 5 km | 5 km | 5 km |
| 10 km | 10 km | 10 km |
| Half marathon | 21.0975 km | Half marathon |
| Marathon | 42.195 km | Marathon |
| Distance in km | Whole km from 1 to 100, entered by the athlete | 1–3 km: Mile · 4–7 km: 5 km · 8–15 km: 10 km · 16–29 km: Half marathon · 30–42 km: Marathon · 43–100 km: Ultra |

- **Distance in km:** The race is the distance the athlete has entered, and the plan is built for that distance: the race, its expected time and its splits are for the entered km. Warm-up, control and recovery follow the distance group, and so do the plan engine's parameters for the distance (Plan-rules.md)
- The distance group of a standard distance is the distance itself

## Intensity levels
| Part | Pace | Heart rate | Used for |
|---|---|---|---|
| Warm-up | Easy/long zone | Easy/long zone | Easy start |
| Strides | Fast and relaxed, up toward race pace | Not controlled | Getting the legs ready |
| The race | Expected race pace, evenly distributed | See Control | The whole distance |
| Cool-down | Recovery zone | Recovery zone | Easy |

Expected race pace is the predicted time for the distance based on current LT pace (VDOT, Feature-006). For the Ultra group the predicted time is only a guide on a flat route. Concrete values are in the program and in Athlete-zones.md.

## Standard format
- **Warm-up + strides + the race + cool-down**, as the variant for the distance group gives
- The first part must not be run faster than the expected race pace: the first 400 m in the Mile group, the first km in the other groups

## Variants
| Variant | Content | Used for | Week role |
|---|---|---|---|
| Mile | Warm-up + 4 × 20″ strides + the race + cool-down | Test race or goal race in the Mile group | Load 1–3; race week |
| 5 km | Warm-up + 4 × 20″ strides + the race + cool-down | Test race or goal race in the 5 km group | Load 1–3; race week |
| 10 km | Warm-up + 4 × 20″ strides + the race + cool-down | Test race or goal race in the 10 km group | Load 1–3; race week |
| Half marathon | Short warm-up + 2 × 20″ strides + the race + cool-down | Test race more than 8 weeks before a shorter goal race, or goal race, in the Half marathon group | Load 1–3; race week |
| Marathon | 5–10 min easy jog, no strides + the race + walk or easy jog | Goal race in the Marathon group | Race week |
| Ultra | 5 min walk or easy jog, no strides + the race + walk | Goal race in the Ultra group | Race week |

*Week role* is used by the plan engine to choose the variant (Plan-rules.md, R-52). A race is never in a deload week.

## Dosing
- The race counts towards the week's volume (see Plan-rules.md)
- The recovery after the race depends on the distance group and is given in Training-Recovery.md (Dosing)
- At most one race per week, and never in a deload week

## Control
- **Mile:** Pace controls the start (splits per 400 m), then feel. Heart rate is not used for control. The last 400 m may well be the fastest
- **5 km:** Pace controls the first 3 km, then feel. Heart rate is not used for control
- **10 km:** Pace controls the first half, then feel. Heart rate is normally around LT HR and is only used as a check
- **Half marathon:** Pace controls, heart rate checks. Heart rate is normally a little below LT HR; if it reaches LT HR before the last 5 km, the pace is reduced
- **Marathon:** Pace controls, heart rate checks. Heart rate is normally in the grey zone (steady) or below; if it reaches LT HR before the last 7 km, the pace is reduced. Carbohydrate is taken regularly from the start, as practised on long runs
- **Ultra:** Heart rate and effort control, not pace. Heart rate stays in the easy/long zone and at most the LT1 ceiling for the first half; walk the climbs. Carbohydrate, fluid and salt are taken regularly from the start, as practised on long runs. The expected time is a guide only – terrain and elevation decide the pace
- Heat, strong wind or a hilly route: adjust the expected time instead of forcing the pace
- Stop if there is pain in tendons or joints – a race is not worth getting injured for

## Data review
- Note time and splits (per 400 m in the Mile group, per km in the others). Average and max heart rate when the race is recorded with a Garmin activity
- **New LT pace** is calculated with VDOT from the time and proposed to the athlete (Feature-007); compare with recent threshold workouts
- **New LT HR** is only proposed from the 10 km and Half marathon groups, and only when the average heart rate is known from Garmin. A result entered manually (distance and time) only gives a new LT pace. Mile, 5 km and Marathon never change LT HR
- **Ultra** never gives an LT proposal: VDOT is not valid beyond the marathon, and terrain and walking decide the time
- Athlete-zones.md is only updated once the athlete has approved the proposal
- Even or negative splits = good pacing and speed endurance. If the pace drops markedly in the last part, the expected race pace was too high, or the fitness is not there for the distance yet
- Compare with the previous race in the same distance group: more even splits at the same or a better time = better speed endurance
