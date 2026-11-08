# Athlete zones – LT zones, heart rate and pace

**This file contains the athlete's concrete zones.** The definition files (Training-Pyramid.md, Training-20x400.md, Training-Tempo.md, Training-10-20-30.md, Training-LongRun.md, Training-EasyRun.md) specify levels relative to LT pace and LT HR; the numbers are here. Values as of program start 2026-09-28. When the LT values are revised, this file is updated.

## Base values

| Parameter | Value |
|---|---|
| LT pace (LT2) | 4:29/km |
| LT HR (LT2) | 169 |
| LT1 HR | 150–155 |
| Max HR | 189 |

## Zones

| Zone | Heart rate | % of LT HR | Pace | Used for |
|---|---|---|---|---|
| Recovery | <130 | <77 % | 6:15+ | Morning runs, jog breaks, start of warm-up |
| Easy / long | 130–145 | 77–86 % | 5:30–6:00 | Easy runs, long run, Sunday volume |
| Grey zone | 146–149 | 86–88 % | – | Avoided for longer periods on long runs |
| LT1 ceiling | 150–155 | 89–92 % | not measured | Upper limit for aerobic work – long runs are kept below |
| Grey zone (steady) | 156–158 | 92–93 % | – | Not a target zone |
| Sub-threshold | 159–164 | 94–97 % | 4:34–4:39 | Rebuilding, first weeks of a block, after a break/illness |
| Threshold | 162–169 | 96–100 % | 4:24–4:34 | Standard threshold workouts (5′ and 8′) |
| Short threshold reps (2′) | does not reach LT HR | – | 4:14–4:19 | 2′ reps in the pyramid |
| Above LT2 | >169 | >100 % | <4:14 | Intervals (200/300 m, 10-20-30) – controlled by pace, not heart rate |

The pace zones from sub-threshold and faster are always calculated from LT pace according to the definition files: threshold LT pace ±5″/km, sub-threshold LT pace +5–10″/km, short reps LT pace −10–15″/km (Training-Pyramid.md, Training-Tempo.md, Training-20x400.md).

## Control rules

- **Easy/long:** heart rate controls. Above 145 for longer periods = grey zone → slow down.
- **Threshold:** pace controls, heart rate checks. Heart rate may only reach 169 at the end of the 8′; if it reaches 169 before minute 6 → +5″/km for the rest of the workout (see Training-Pyramid.md).
- **Heat, wind, hills:** run by heart rate, not pace.
- **Intervals above LT2:** pace from the current program (200 m/300 m); heart rate lags behind and is not used for control.

## Garmin heart rate zones (set manually)

| Garmin zone | Heart rate | Corresponds to |
|---|---|---|
| Z1 | <130 | Recovery |
| Z2 | 130–145 | Easy / long |
| Z3 | 146–158 | Grey zone + LT1 ceiling |
| Z4 | 159–169 | Sub-threshold + threshold |
| Z5 | 170–189 | Above LT2 |

## Revision

- The LT values are revised when threshold workouts show the same pace at a 3–5 beats lower heart rate in 2 workouts in a row, or when a test gives new data.
- LT1 pace is not measured. It can be estimated from long runs with a stable heart rate of 150–155 and low decoupling (<5 %).
