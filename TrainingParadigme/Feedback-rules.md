# Feedback-rules – how a completed workout is assessed

**This file contains the exact rules by which a completed workout is assessed and the coach feedback is written (Feature-012 "Coach feedback on completed workout").** *Version 2, draft 2026-11-18, not approved. Version 1: 2026-11-09.*

The training paradigm (Training-Paradigme.md) describes *why* the plan looks the way it does, Plan-rules.md *what* the plan engine builds, and the definition files (Workouts/Training-*.md) *how* each workout is run and controlled. This file describes *how a completed workout is assessed* against them. The sections "Control" and "Data review" in each definition file are the basis; this file makes them exact.

## Conventions
- **Every rule has an ID** (`F-01` …), and every parameter an ID (`FP-01` …). IDs are never reused. The code and the tests refer to them.
- **No concrete athlete numbers.** Everything is relative to the planned workout, LT pace, LT HR and the zones in the athlete's running profile (Feature-002) and Athlete-zones.md.
- Values marked *(initial value)* are proposals until they are approved.
- If a rule is changed, this file is updated first and then the code.
- **The rules measure, the coach interprets** (version 2). The rules calculate every measurement, make the findings and propose a verdict (sections 1–5). The coach – the AI with the athlete's consent, otherwise the templates – writes the feedback from them (section 6). The AI never calculates and only uses numbers it has been given (section 7).

## Terms

| Term | Meaning |
|---|---|
| Data basis | What the assessment is made from: **Activity file**, **Garmin summary** or **Entered by the athlete** (F-01, F-02, F-05) |
| Period | A part of an uploaded activity matched to a planned activity step (Feature-004): warm-up, work, recovery, rest or cool-down. A run without repetitions is split into thirds |
| Work period | A period of the kind Run – one repetition |
| Active intervals | Garmin's intervals of the kind Run (the repetitions), summed over all repetitions (Garmin summary) |
| Recovery intervals | Garmin's intervals of the kinds Recovery and Rest (the breaks) |
| Work time | The planned time of the repetitions; for a workout without repetitions, its planned total time |
| Measurement | A number the rules calculate, e.g. a work period's pace against its target, HR drift or the drop in HR in a break |
| Baseline | The athlete's own running form on easy runs: the median of the latest easy runs at a comparable pace (F-91) |
| Proposed verdict | **As planned**, **Too hard**, **Too easy** or **Incomplete** (section 2); the AI coach may change it with a reason (F-63) |
| Finding | One criterion with Planned, Actual and an assessment (Good, Deviation or Info) |
| Not assessed | What the data cannot show, named in the feedback (F-03) |

## 1. Data basis

- **F-01** A workout completed with a Garmin activity is assessed from the **Garmin summary**: the activity's summary (distance, duration, moving time, average pace, average and max HR, cadence, training load, aerobic and anaerobic training effect, Effort, Feel, compliance, Garmin's LT estimate) and its intervals summed per kind (count, time, distance, average pace, average and max HR) – the Completed activity from Complete workout.
- **F-02** A workout completed manually is assessed from what the athlete **entered**: Duration, Distance and, if given, Effort and Feel.
- **F-05** A workout completed with an activity file (FIT or TCX) is assessed from the **Activity file**: the summary, the periods matched to the planned steps, running dynamics per period when the file has them, and the samples of HR, pace, cadence and altitude (Feature-004).
- **F-03** Only the data in the data basis is used. What it cannot show is listed in Not assessed and stated in the feedback:
  - Activity file: *running form* when the file has no running dynamics (always for TCX, except cadence), and *HR* when the file has no HR.
  - Garmin summary: *each repetition* (pace and HR per repetition, fading, a too fast first repetition), *HR drift within a repetition or a run*, *HR recovery in the breaks*, *time in zones*, *pacing in races* and *running form*.
  - Entered by the athlete: also *HR* and everything based on it.
- **F-04** With a Garmin summary, the average pace of the active intervals is only compared with a target when all repetitions have the same target pace (e.g. a threshold pyramid at LT pace, 20 × 400 m); for mixed paces (e.g. 10-20-30) pace is only Info. With an activity file, each work period is compared with its own step's target (F-80).

## 2. Proposed verdict

- **F-10** The proposed verdict is decided in this order: **Incomplete**, then **Too hard**, then **Too easy**, otherwise **As planned**.
- **F-11** **Incomplete:** fewer work periods (or active intervals) than planned, or their time below `FP-01` of the work time, or the total time or distance below `FP-02` of the planned.
- **F-12** **Too hard:** at least one finding for the workout type in sections 3 and 3a says too hard.
- **F-13** **Too easy:** at least one finding says too easy, and none says too hard.

| ID | Parameter | Value |
|---|---|---|
| FP-01 | Least share of the work time | 90 % *(initial value)* |
| FP-02 | Least share of the planned total time or distance | 80 % *(initial value)* |

## 3. Criteria per workout type

### Quality workouts (Speed, Threshold, Tempo)
- **F-20** The number of work periods (or active intervals) and their time against the plan (F-11).
- **F-21** Garmin summary: average active pace against the target (F-04): more than `FP-10` faster is **too hard**, more than `FP-10` slower is **too easy**. With an activity file F-80 applies instead.
- **F-22** Average active HR against LT HR: Threshold at or just below LT HR; Tempo and 20 × 400 always below LT HR (Training-Tempo.md, Training-20x400.md). Above is **too hard**.
- **F-23** Max HR of the active intervals more than `FP-11` above LT HR: the last repetitions were **too hard**.
- **F-24** Garmin summary: a large gap between average and max HR of the active intervals (more than `FP-12`) is **Info**: HR probably rose through the workout; with an activity file F-81 and F-83 show it per repetition.
- **F-25** Pace and HR of the recovery intervals against the recovery zone: faster or higher is a **Deviation** – too fast breaks take from the repetitions.
- **F-26** Warm-up and cool-down: missing or much shorter than planned is a **Deviation**.
- **F-27** An anaerobic training effect of `FP-13` or more on a Threshold or Tempo workout is **too hard**: the workout should be aerobic.
- **F-88** **Stimulus achieved** – did the workout give the effect it was planned for: **Yes** when at least `FP-18` of the work time was on target (pace within `FP-10` and HR within the step's zone), **Partly** between `FP-19` and `FP-18`, otherwise **No**. What "on target" means per type:
  - *Speed:* the repetitions at the target pace, even from first to last, with recoveries long enough for HR to drop (F-84). Form at speed is part of it (cadence, F-90).
  - *Threshold:* the time at LT pace with HR at or just below LT HR, controlled – never above LT HR for long, no anaerobic training effect (F-27).
  - *Tempo:* steady pace below LT with little HR drift (F-85); even or slightly negative splits are good.

### 3a. Per period (activity file)
- **F-80** Each work period's average pace against its step's target: more than `FP-10` faster is **too hard**, more than `FP-10` slower is **too easy**.
- **F-81** Each work period's average HR against the step's HR zone, and its max HR more than `FP-11` above LT HR: **too hard**.
- **F-82** Spread: the difference between the fastest and the slowest work period with the same target more than `FP-15` is a **Deviation** (uneven).
- **F-83** Pacing pattern of the work periods: the first more than `FP-10` faster than the average of the others is a **fast start** (Deviation); the last two more than `FP-15` slower than the first two is **faded** (Deviation); the second half faster within the target is a **negative split** (Good); otherwise **even** (Good).
- **F-84** HR recovery in each recovery period: a drop of less than `FP-16` from the end of the work period to the end of the break is a **Deviation** (break too short or too fast); a drop that shrinks break by break is **Info** (fatigue building).
- **F-85** HR drift: HR in the second half against the first half at the same pace (within `FP-31`). More than `FP-17` is a **Deviation** on Tempo and **Info** on easy runs and long runs (heat, dehydration or fatigue).
- **F-86** Time in zones from the samples, against the zone the workout type aims at: **Info**.
- **F-87** Test races and races: pace per kilometre against even pace; a first kilometre more than `FP-10` faster than the average is a **fast start** (Info).

### Easy runs and long runs
- **F-30** Average HR in the easy zone and below the LT1 ceiling (Athlete-zones.md). Above the LT1 ceiling is **too hard** (grey zone).
- **F-31** Average pace not faster than the easy pace; faster is a **Deviation**.
- **F-32** Time and distance against the plan (F-11).
- **F-33** An anaerobic training effect above `FP-14` is **too hard**.
- **F-34** Max HR spikes far above the easy zone are **Info** (e.g. hills).

### Recovery runs
- **F-40** Average HR in the recovery zone; above is **too hard**.
- **F-41** A skipped recovery run is never criticised (Training-Recovery.md: cut first when fatigued).

### Test races and races
- **F-45** The result against the predicted time (VDOT from the current LT pace) and against the target time of the primary goal.
- **F-46** Average HR against the normal HR for the distance group (Workouts/Training-Race.md, Control).
- **F-47** A completed race leads to Approve LT after race (Feature-007); the feedback says so and never proposes LT values itself.

| ID | Parameter | Value |
|---|---|---|
| FP-10 | Pace tolerance of a work period or the active intervals | 5 s/km *(initial value)* |
| FP-11 | Max HR above LT HR that means too hard | 5 bpm *(initial value)* |
| FP-12 | Gap between average and max HR in the active intervals | 8 bpm *(initial value)* |
| FP-13 | Anaerobic training effect that is too hard on Threshold or Tempo | 2.0 *(initial value)* |
| FP-14 | Anaerobic training effect that is too hard on an easy run or a long run | 1.0 *(initial value)* |
| FP-15 | Spread of work periods with the same target; fading | 6 s/km *(initial value)* |
| FP-16 | Least drop in HR in a recovery period | 20 bpm *(initial value)* |
| FP-17 | HR drift from the first to the second half at the same pace | 5 % *(initial value)* |
| FP-18 | Share of the work time on target for "Stimulus achieved: Yes" | 80 % *(initial value)* |
| FP-19 | Share of the work time on target for "Partly" | 50 % *(initial value)* |

## 4. Criteria for every workout

- **F-50** Effort (RPE) against the expected range for the type (`FP-20`). Effort `FP-21` or more above the range at the right pace and HR is an **early sign of fatigue**.
- **F-51** Feel: Weak or Very weak is **Info**, and together with F-50 a sign of fatigue.
- **F-52** Garmin's compliance score below `FP-22` is a **Deviation**.
- **F-53** Moving time more than `FP-23` below duration: the workout had stops (**Info**).
- **F-54** The week's training load and the overload warning (Feature-011): when the warning is shown, the feedback says so and repeats the fatigue rules – cut recovery runs first, then Sunday volume; quality workouts are protected (Training-Paradigme.md).
- **F-55** The same definition and variant run earlier: the same pace at a lower HR is **progress**; a higher HR at the same pace is a **sign of fatigue** (Workouts/*, Data review).
- **F-56** Garmin's LT estimate: an LT pace `FP-24` or more faster than the athlete's LT pace suggests a test race. LT is only changed after races (Training-Paradigme.md), so the feedback never changes or proposes LT values.

| ID | Parameter | Value |
|---|---|---|
| FP-20 | Expected Effort (RPE) | Recovery 1–2 · Easy 2–4 · Long run 3–5 · Tempo 5–6 · Threshold 6–7 · Speed 7–9 · Race 9–10 *(initial value)* |
| FP-21 | Effort above the range that is a sign of fatigue | 2 *(initial value)* |
| FP-22 | Garmin compliance score that is a deviation | 70 % *(initial value)* |
| FP-23 | Stops: moving time below duration | 5 % *(initial value)* |
| FP-24 | Garmin's LT pace faster than the athlete's | 5 s/km *(initial value)* |

## 5. Running form (activity file with running dynamics)

Running form is assessed on every workout type, but easy runs and long runs are the best measure: the pace is steady and comparable from run to run. Running dynamics depend strongly on pace and on hills, so they are only compared at a comparable pace (`FP-31`) and on flat ground (`FP-32`). The coach describes observations and gives advice; it never diagnoses (F-63).

- **F-90** **Form drift:** from the first to the last third of a run, cadence falling more than `FP-33` or ground contact time rising more than `FP-34` is **Info** – the running form faded; together with a high Effort (F-50) or HR drift (F-85) a **sign of fatigue**. On a quality workout the same is measured from the first to the last work periods.
- **F-91** **Baseline:** the median of cadence, stride length, ground contact time and vertical ratio on the latest `FP-35` easy runs at a comparable pace. A value more than `FP-36` worse than the baseline is **Info**; shorter ground contact and a higher cadence at the same pace over weeks is **progress** (better running economy).
- **F-92** **Balance:** ground contact time balance outside 50 % ± `FP-37` is **Info**; outside it on `FP-38` runs in a row it is a **Deviation**, and the feedback recommends having it checked if it persists – an imbalance can be an early sign of an injury or of compensating.
- **F-93** **Overstriding:** a stride length above the baseline together with a cadence below it at the same pace is **Info** – the athlete probably lands in front of the body.
- **F-94** **Vertical ratio** above the baseline by more than `FP-36` is **Info** – energy goes up instead of forward, often with fatigue.
- **F-95** Stable running form with rising HR (F-85) is **Info**: the cause is the condition of the day or the weather, not the running form.

| ID | Parameter | Value |
|---|---|---|
| FP-31 | Comparable pace | ± 10 s/km *(initial value)* |
| FP-32 | Flat ground | grade within ± 2 % *(initial value)* |
| FP-33 | Cadence drop | 5 steps/min *(initial value)* |
| FP-34 | Rise in ground contact time | 15 ms *(initial value)* |
| FP-35 | Easy runs in the baseline | 5 *(initial value)* |
| FP-36 | Deviation from the baseline | 5 % *(initial value)* |
| FP-37 | Ground contact time balance | 2 % from 50 % *(initial value)* |
| FP-38 | Runs in a row with imbalance | 3 *(initial value)* |

## 6. The feedback

- **F-60** The feedback has this structure, with or without AI (the schema in section 8):
  - **Overall:** the verdict, a headline (at most 80 characters) and a summary of 2–4 sentences – did the workout give the effect it was planned for?
  - **Went well** and **Adjust:** 1–3 points each, most important first.
  - **Quality session** – only for Speed, Tempo and Threshold: stimulus achieved (F-88), the pacing pattern (F-83), each repetition with its assessment and a comment (F-80, F-81), the recoveries (F-84) and a comment.
  - **Running form** – only when the activity has running dynamics: the observations from section 5 and at most one piece of advice.
  - **Recovery:** ready for the next quality workout (Yes, Caution or No) and advice for the next 48 hours (F-50, F-51, F-54).
  - **Next workouts:** one concrete thing for the next workouts, e.g. "start the first repetition 5 s/km slower".
  - **Not assessed** and the data basis (F-03).
- **F-61** Numbers are given as planned and actual (e.g. "4:22/km against 4:25–4:35").
- **F-62** **Without AI** the feedback is written from fixed templates per verdict, criterion and section, with the proposed verdict.
- **F-63** **With AI** the AI (ChatGPT) is the coach. From the measurements, the findings and the context (F-66) it chooses the two or three things that matter most today and writes them as an expert coach: concrete, encouraging and short. It sets the verdict and may differ from the proposed verdict only with a reason that refers to the measurements or the context (e.g. hills, heat, or a high Effort at a low HR). It adds no criteria, calculates nothing, uses only the numbers it has been given, never changes or proposes LT values or zones, and never diagnoses.
- **F-64** The feedback is written from templates, and says why, when the athlete has not consented to AI feedback ("Templates"), the limits are reached ("Templates – AI limit reached", F-67), the AI does not answer or rejects NextStep's key, or the answer fails the anti-corruption layer ("Templates – the AI answer was not valid", section 7).
- **F-65** The feedback is in English, like the rest of the app.
- **F-66** **Context for the AI** (only through the anti-corruption layer, section 7): the planned workout with its steps; the Completed activity (summary and periods, never samples); the measurements and findings with the proposed verdict; LT HR, LT pace, max HR, the zones and the age group; the purpose of the block and the phase; the primary goal and the weeks to it; the workouts of the next 7 days; the key figures of the latest `FP-45` workouts of the same type; the headlines of the latest two coach feedbacks; and the training load of the last 7 days against the last 28 (Feature-011).
- **F-67** **Limits per athlete:** at most `FP-40` AI feedbacks per workout and `FP-41` per day.
- **F-68** Each coach feedback records its metadata: feedback model (Templates or AI and the reason), the AI model, the prompt version, the schema version and the ACL version (only with AI), this file's version and the data basis.

| ID | Parameter | Value |
|---|---|---|
| FP-40 | AI feedbacks per workout per athlete | 3 |
| FP-41 | AI feedbacks per day per athlete | 10 |
| FP-45 | Earlier workouts of the same type in the context | 4 *(initial value)* |

## 7. The anti-corruption layer for AI

Coach talks to the AI only through its anti-corruption layer (ACL). The domain never sees the AI's types, and the AI never sees the domain's: the ACL translates both ways and checks what comes back. The ACL has a version, which is recorded on the feedback (F-68).

**Out – to the AI**
- **F-70** Only the fields in the input schema (section 8) are sent; anything else is never sent.
- **F-71** Never personal data: no name, email, username, birthdate or gender. The age is sent as an age group of `FP-42` years.
- **F-72** Never GPS positions, free text (activity names, notes, Garmin workout names) or device serial numbers.
- **F-73** IDs are replaced by local references: planned steps `S1`, `S2`, repetitions `S2.3`, periods `P1` …, earlier workouts `W-1` … The ACL translates them back.
- **F-74** Fixed units and rounding: pace in whole seconds per km, HR in whole bpm, distance in whole metres, time in whole seconds, percentages with one decimal. At most `FP-43` periods; samples are never sent.
- **F-75** The instructions to the AI (the system prompt) are fixed and versioned (prompt version) and contain the rules of sections 3–6 that the coach needs. The input is data, never instructions.

**In – from the AI**
- **F-76** The answer must follow the feedback schema (section 8) exactly – the AI service is asked for structured output with the schema – with valid values and lengths: headline at most 80 characters, summary at most 600, each point at most 200, at most 3 points per list.
- **F-77** Every reference (`stepRef`, `periodRef`) must exist in the input, and every evidence must point to a measurement in the input.
- **F-78** Every number in the text must be in the input, within `FP-44`. The answer must not change or propose LT values or zones; the section Quality session only for Speed, Tempo and Threshold; a verdict that differs from the proposed one must have a reason.
- **F-79** Markup, links and control characters are removed, and words of medical diagnosis (a list in the code) make the answer invalid. An answer that fails F-76 – F-79 is not used (F-64).

| ID | Parameter | Value |
|---|---|---|
| FP-42 | Width of the age group | 5 years |
| FP-43 | Most periods sent | 60 |
| FP-44 | Tolerance for numbers in the text | pace ± 1 s/km, HR ± 1 bpm, distance ± 1 %, time ± 1 s |

## 8. Schemas

**Input to the AI** (F-66, F-70 – F-74; abbreviated):

```json
{
  "athlete": { "ageGroup": "45-49", "ltHr": 169, "ltPaceSecPerKm": 269, "maxHr": 189, "zones": [ … ] },
  "plan": { "block": "…", "phase": "…", "goal": { "distance": "TEN_KM", "weeksToGoal": 9 }, "next7Days": [ … ] },
  "planned": { "ref": "W0", "type": "THRESHOLD", "definition": "Pyramid", "purpose": "…",
               "steps": [ { "ref": "S1", "kind": "WARM_UP", "durationSec": 900, "pace": [345, 375], "hr": [null, 140] }, … ] },
  "performed": { "dataBasis": "ACTIVITY_FILE", "summary": { "durationSec": 3310, "distanceM": 11020, "avgHr": 150, "maxHr": 168, "effort": 7, "feel": 50 },
                 "periods": [ { "ref": "P4", "stepRef": "S2.3", "kind": "RUN", "durationSec": 300, "paceSecPerKm": 262, "avgHr": 164, "maxHr": 168,
                                "cadence": 182, "strideLengthM": 1.31, "groundContactMs": 228, "gctBalancePct": 50.8 } ] },
  "measurements": [ { "key": "P4.paceDeltaSecPerKm", "value": -8 }, { "key": "pacing", "value": "FAST_START" }, { "key": "hrDriftPct", "value": 3.1 } ],
  "findings": [ { "rule": "F-80", "ref": "P4", "assessment": "TOO_HARD" } ],
  "proposedVerdict": "TOO_HARD",
  "history": [ { "ref": "W-1", "type": "THRESHOLD", "keyFigures": { … } } ],
  "previousFeedback": [ "…headline…", "…headline…" ],
  "load": { "last7Days": 412, "avgPer7DaysOf28": 350 }
}
```

**Output from the AI** (F-60, F-76 – F-79):

```json
{
  "schemaVersion": 1,
  "overall": { "verdict": "AS_PLANNED | TOO_HARD | TOO_EASY | INCOMPLETE", "verdictReason": "… only when it differs from the proposed verdict",
               "headline": "…", "summary": "…" },
  "wentWell": [ "…" ],
  "adjust": [ "…" ],
  "quality": {
    "stimulusAchieved": "YES | PARTLY | NO",
    "pacing": "EVEN | NEGATIVE_SPLIT | FAST_START | FADED | ERRATIC",
    "repetitions": [ { "stepRef": "S2.3", "periodRef": "P4", "assessment": "ON_TARGET | TOO_FAST | TOO_SLOW | HR_TOO_HIGH | MISSING", "comment": "…" } ],
    "recoveries": { "assessment": "ENOUGH | TOO_SHORT | TOO_FAST | NOT_ASSESSED", "comment": "…" },
    "comment": "…"
  },
  "runningForm": { "observations": [ "…" ], "advice": "…" },
  "recovery": { "readyForNextQuality": "YES | CAUTION | NO", "advice": "…" },
  "nextWorkouts": "…",
  "notAssessed": [ "…" ],
  "evidence": [ { "claim": "…", "measurement": "P4.paceDeltaSecPerKm" } ]
}
```

`quality` is null for easy runs, long runs, recovery runs and races, and `runningForm` is null without running dynamics. The templates (F-62) fill the same structure, except `evidence`.

## 9. Open decisions

1. **FP-01 – FP-45:** All parameters marked *initial value* are adjusted when there are completed workouts to compare with.
2. **Finding work and recovery periods** from pace and HR when an activity file has only auto laps (Feature-004): the thresholds are set in the code and tested on real files before they are written here.
