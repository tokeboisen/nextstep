# Feedback-rules – how a completed workout is assessed

**This file contains the exact rules by which a completed workout is assessed and the coach feedback is written (Feature-012 "Coach feedback on completed workout").** *Draft 2026-11-09, not approved.*

The training paradigm (Training-Paradigme.md) describes *why* the plan looks the way it does, Plan-rules.md *what* the plan engine builds, and the definition files (Workouts/Training-*.md) *how* each workout is run and controlled. This file describes *how a completed workout is assessed* against them. The sections "Control" and "Data review" in each definition file are the basis; this file makes them exact.

## Conventions
- **Every rule has an ID** (`F-01` …), and every parameter an ID (`FP-01` …). IDs are never reused. The code and the tests refer to them.
- **No concrete athlete numbers.** Everything is relative to the planned workout, LT pace, LT HR and the zones in the athlete's running profile (Feature-002) and Athlete-zones.md.
- Values marked *(initial value)* are proposals until they are approved.
- If a rule is changed, this file is updated first and then the code.
- **One assessment, two ways of writing.** The rules always make the assessment. Feedback with or without AI is written from the same assessment, so the verdict and the findings never differ (F-60).

## Terms

| Term | Meaning |
|---|---|
| Data basis | What the assessment is made from: **Garmin summary** or **Entered by the athlete** (F-01) |
| Active intervals | Garmin's intervals of the kind Run (the repetitions), summed over all repetitions |
| Recovery intervals | Garmin's intervals of the kinds Recovery and Rest (the breaks) |
| Work time | The planned time of the repetitions; for a workout without repetitions, its planned total time |
| Verdict | **As planned**, **Too hard**, **Too easy** or **Incomplete** (section 2) |
| Finding | One criterion with Planned, Actual and an assessment (Good, Deviation or Info) |
| Not assessed | What the data cannot show, named in the feedback (F-03) |

## 1. Data basis

- **F-01** A workout completed with a Garmin activity is assessed from the **Garmin summary**: the activity's summary (distance, duration, moving time, average pace, average and max HR, cadence, training load, aerobic and anaerobic training effect, Effort, Feel, compliance, Garmin's LT estimate) and its intervals summed per kind (count, time, distance, average pace, average and max HR) – the Completed activity from Complete workout.
- **F-02** A workout completed manually is assessed from what the athlete **entered**: Duration, Distance and, if given, Effort and Feel.
- **F-03** Only the data in the data basis is used. What it cannot show is listed in Not assessed and stated in the feedback:
  - Garmin summary: *each repetition* (pace and HR per repetition, fading, a too fast first repetition), *HR drift within a repetition or a run*, *HR recovery in the breaks*, *time in zones* and *pacing in races*.
  - Entered by the athlete: also *HR* and everything based on it.
- **F-04** Average pace of the active intervals is only compared with a target when all repetitions have the same target pace (e.g. a threshold pyramid at LT pace, 20 × 400 m). For mixed paces (e.g. 10-20-30) pace is only Info.

## 2. Verdict

- **F-10** The verdict is decided in this order: **Incomplete**, then **Too hard**, then **Too easy**, otherwise **As planned**.
- **F-11** **Incomplete:** fewer active intervals than planned, or the active intervals' time below `FP-01` of the work time, or the total time or distance below `FP-02` of the planned.
- **F-12** **Too hard:** at least one finding for the workout type in section 3 says too hard.
- **F-13** **Too easy:** at least one finding says too easy, and none says too hard.

| ID | Parameter | Value |
|---|---|---|
| FP-01 | Least share of the work time | 90 % *(initial value)* |
| FP-02 | Least share of the planned total time or distance | 80 % *(initial value)* |

## 3. Criteria per workout type

### Quality workouts (Speed, Threshold, Tempo)
- **F-20** The number of active intervals and their time against the plan (F-11).
- **F-21** Average active pace against the target (F-04): more than `FP-10` faster is **too hard**, more than `FP-10` slower is **too easy**.
- **F-22** Average active HR against LT HR: Threshold at or just below LT HR; Tempo and 20 × 400 always below LT HR (Training-Tempo.md, Training-20x400.md). Above is **too hard**.
- **F-23** Max HR of the active intervals more than `FP-11` above LT HR: the last repetitions were **too hard**.
- **F-24** A large gap between average and max HR of the active intervals (more than `FP-12`) is **Info**: HR probably rose through the workout; it can only be confirmed per repetition (F-03).
- **F-25** Pace and HR of the recovery intervals against the recovery zone: faster or higher is a **Deviation** – too fast breaks take from the repetitions.
- **F-26** Warm-up and cool-down: missing or much shorter than planned is a **Deviation**.
- **F-27** An anaerobic training effect of `FP-13` or more on a Threshold or Tempo workout is **too hard**: the workout should be aerobic.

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
| FP-10 | Pace tolerance of the active intervals | 5 s/km *(initial value)* |
| FP-11 | Max HR above LT HR that means too hard | 5 bpm *(initial value)* |
| FP-12 | Gap between average and max HR in the active intervals | 8 bpm *(initial value)* |
| FP-13 | Anaerobic training effect that is too hard on Threshold or Tempo | 2.0 *(initial value)* |
| FP-14 | Anaerobic training effect that is too hard on an easy run or a long run | 1.0 *(initial value)* |

## 4. Criteria for every workout

- **F-50** Effort (RPE) against the expected range for the type (`FP-20`). Effort `FP-21` or more above the range at the right pace and HR is an **early sign of fatigue**.
- **F-51** Feel: Weak or Very weak is **Info**, and together with F-50 a sign of fatigue.
- **F-52** Garmin's compliance score below `FP-22` is a **Deviation**.
- **F-53** Moving time more than `FP-23` below duration: the workout had stops (**Info**).
- **F-54** The week's training load and the overload warning (Feature-011): when the warning is shown, the feedback says so and repeats the fatigue rules – cut recovery runs first, then Sunday volume; quality workouts are protected (Training-Paradigme.md).
- **F-55** The same definition and variant run earlier with a Garmin activity: the same pace at a lower HR is **progress**; a higher HR at the same pace is a **sign of fatigue** (Workouts/*, Data review).
- **F-56** Garmin's LT estimate: an LT pace `FP-24` or more faster than the athlete's LT pace suggests a test race. LT is only changed after races (Training-Paradigme.md), so the feedback never changes or proposes LT values.

| ID | Parameter | Value |
|---|---|---|
| FP-20 | Expected Effort (RPE) | Recovery 1–2 · Easy 2–4 · Long run 3–5 · Tempo 5–6 · Threshold 6–7 · Speed 7–9 · Race 9–10 *(initial value)* |
| FP-21 | Effort above the range that is a sign of fatigue | 2 *(initial value)* |
| FP-22 | Garmin compliance score that is a deviation | 70 % *(initial value)* |
| FP-23 | Stops: moving time below duration | 5 % *(initial value)* |
| FP-24 | Garmin's LT pace faster than the athlete's | 5 s/km *(initial value)* |

## 5. The feedback

- **F-60** The feedback is written from the assessment: a **summary** with the verdict; **Went well** – one or two findings that are Good; **Adjust** – one or two findings that are Deviations or too hard/too easy, most important first; **Next workouts** – what it means for the next quality workout and the rest of the week; and the **data basis** with Not assessed.
- **F-61** At most two points under Went well and two under Adjust. Numbers are given as planned and actual (e.g. "4:22/km against 4:25–4:35").
- **F-62** **Without AI** the feedback is written from fixed templates per verdict and criterion.
- **F-63** **With AI** the feedback is written by Claude from the assessment, the planned workout and the zones. Claude must keep the verdict and the findings, must not add criteria or numbers, and writes as an expert coach: concrete, encouraging and short. The athlete's name, email and other personal data are never sent.
- **F-64** If the AI does not answer or rejects the AI API key, the feedback is written from templates, and it says why.
- **F-65** The feedback is in English, like the rest of the app.

## 6. Later: the activity file (FIT)

Not in the first version. When Complete workout imports the activity file (FIT), the assessment gets more criteria, and Not assessed gets shorter (F-03): pace and HR per repetition, fading and a too fast first repetition, HR drift within a repetition and through a long run, HR recovery in the breaks, time in zones, and pacing in races. The writing (section 5) is unchanged.

## 7. Open decisions

1. **FP-01 – FP-24:** All parameters are initial values. They are adjusted when there are completed workouts to compare with.
2. **F-04:** Workouts with mixed target paces (10-20-30) can only be assessed per repetition from the activity file.
