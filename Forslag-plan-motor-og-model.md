# Proposal: plan engine, rules file and changes to the model

*Draft 8 November 2026. Answers points 1–5 and 8 in the review of what is missing in NextStep. Nothing in the model, the code or `TrainingParadigme/` has been changed yet.*

Numbers marked *(5k-2026)* are derived from the current program and are proposals for start values, not decided rules.

---

## 1. The plan engine (Feature-003)

### Yes to a rules file next to the paradigm

It is a good idea. Today three kinds of knowledge are mixed, and each needs its own file:

| File | Content | Read by |
|---|---|---|
| `Training-Paradigme.md` | **Why:** principles, phases and philosophy. As today. | People and Claude |
| `Plan-rules.md` (new) | **What:** precise, numbered rules (`R-01`, `R-02` …) and parameter tables that the algorithm follows. No prose that can be read in two ways. | The plan engine, tests and Claude |
| `Training-*.md` | **How:** how the individual workout type is performed, with a fixed table of variants that the engine chooses from. | The athlete, Claude and the plan engine |

The rules file must follow the same conventions as the rest of `TrainingParadigme/`:
- **No concrete athlete numbers.** Everything is relative to LT pace, LT heart rate and weekly volume. The athlete's numbers appear only in the profile.
- **Each rule has an ID** that the code and the tests refer to, like the element IDs in the model (`CMD-01`).
- **When a rule changes**, the rules file is edited first and then the code. It is the same principle as "the model is the source" in EventModelling.
- **Feature-003 refers to the rules file** instead of repeating the rules. The feature's own rules are about *when* calculation happens. The rules file is about *what* is calculated.

The parameters could also live in a YAML file that the engine reads directly. That prevents the rules file and the code from drifting apart, but makes the rules file harder to read. I recommend Markdown with tables to start with, and tests that refer to the rule IDs.

### Model for the algorithm

The engine runs in eight steps. Steps 1–3 are CMD-02 "Plan blocks and weeks", and steps 4–8 are CMD-01 "Calculate workouts".

**Input:** primary goal (distance and date), test races, Plan start, zones (LT pace and LT heart rate), weekly distance, available days with focus, and injury status (new, see point 4).

#### Step 1: Horizon
- Number of weeks = from Plan start up to and including the goal week. At least 4 weeks (already exists).

#### Step 2: Phases and blocks
- The plan is divided into **blocks of 4 weeks: 3 load weeks and 1 deload week** *(5k-2026: weeks 1–4, 5–8, 9–12)*.
- The blocks are counted **backwards from the goal week**. The last block is always **sharpening** and ends with the **race week**, which replaces the block's deload.
- The blocks before are the **general phase**. Surplus weeks (the number of weeks not divisible by 4) are placed at the front as **run-in** without deload.
- Injury status "Returning" or an athlete over 45 gives blocks of **3 weeks (2 + 1)**. The paradigm says deload every 3rd–4th week.
- **"Run longer"** has no sharpening and no race week. All blocks are general.

> **Decision:** The paradigm says the race-specific phase is 6–8 weeks. 5k-2026 has only 4 weeks (block 3). Should sharpening be 1 block (as in 5k-2026) or 2 blocks (as in the paradigm) when the plan is 12 weeks or longer?

#### Step 3: Weekly volume
Volume does not count recovery runs (already decided).

| Rule | Proposal | 5k-2026 |
|---|---|---|
| Start volume | Weekly distance from the profile | 31 km |
| Increase per load week | at most +10 %; conservative profile at most +7 % | +8 to +11 % |
| Deload week | −20 % of the week before | −14 to −24 % |
| After deload | Same volume as the last load week | 35 → 35, 42 → 39 |
| Ceiling | Start volume × 1.4, and at most the distance's ceiling (see table) | 31 → 43 (× 1.39) |
| Race week | 75 % of the highest week | 32 of 43 |
| "Run longer" | Same increase, ceiling × 1.4, no race week | – |

The distance's ceiling is a parameter table in the rules file (5 km, 10 km, half marathon) with numbers you need to set.

#### Step 4: The days of the week
- The focus of the weekdays comes from the profile (Feature-002 CMD-03): Speed, Threshold/Tempo, Long run, Easy or Recovery. **The engine does not choose days.** The rule of at most two quality workouts, never on consecutive days, is already enforced in Feature-002.
- Test races and goal races take the place of the quality workout (already exists).

#### Step 5: Weekly volume distributed over the days
1. **Long run** = 25–30 % of weekly volume *(5k-2026: 23 % → 28 %)*. It increases by at most 1 km per load week and has a ceiling per distance (parameter). In the deload week it is shorter.
2. **Quality workouts** get the distance the chosen variant gives, including warm-up and cool-down (step 7).
3. **Easy days** share the rest equally, with a minimum (e.g. 3 km). If the rest is too small, the long run and the easy days are cut, and the quality workout is protected (the paradigm).
4. **Recovery days** are rest or an optional recovery run, which does not count.

#### Step 6: Choice of workout
- Each day gets a workout of **the type the day's focus has**, chosen among the definition files (already exists as a rule).
- **Rotation:** If there are several definitions of the same type, they rotate in a fixed order. The Threshold/Tempo day currently has three definitions: pyramid → tempo → 20 × 400 *(5k-2026)*.
- **Variant based on the week's role:** Each definition file gets a fixed table, *Variants*, with a column that says when the variant is used: `run-in`, `load 1`, `load 2`, `load 3`, `deload` and `race week`. The engine looks up the week's role. Training-Pyramid.md already has almost that table (2-4-6-4-2 for the first week, 2-5-8-5-2 as standard, 2-5-5-2 for deload, 3 × 3′ in the race week). 10-20-30 progresses from 2 to 3 to 4 series *(5k-2026)*.
- **Dosage:** If the threshold work is above about 10 % of weekly volume, the shorter variant is chosen (Training-Pyramid.md, Dosage).
- **Sharpening requires more definitions.** The paradigm describes 5 km sharpening as "800–1200 m @5K pace with short jog breaks", and 10 km as "1–2 km @10K pace". None of them has a definition file, so **the engine cannot build a race-specific phase until they are written**. 5k-2026 makes do with 10-20-30 and threshold in block 3.

#### Step 7: Warm-up and cool-down
The rules file gets a fixed table, *Wrapping*, per type. A definition file can set its own, which then takes precedence.

| Type | Warm-up | Strides | Cool-down |
|---|---|---|---|
| Speed | 15 min in the easy zone | 4 × 20″ | 10 min in the recovery zone |
| Threshold and Tempo | 15 min in the easy zone | – | 10 min in the recovery zone |
| Race and test | 15 min in the easy zone | 4 × 20″ | 10 min in the recovery zone |
| Long run, Easy and Recovery | – | – | – |

The minutes are proposals. 5k-2026 writes "WU + 4×20″ strides + … + CD" without times.

#### Step 8: Pace, heart rate and check
- Each step gets zone, pace and heart rate from the current zones (already exists).
- **Validation at the end:** at most +10 % per week, at most two quality workouts, threshold ≤ 10 %, race week and at least 4 weeks. If a week breaks a rule, cuts are made in the priority order of the paradigm: recovery runs first, then Sunday volume, and quality workouts last.

### Changes to the model (Feature-003)
- **AGG-03 Training plan:** Weeks get `Phase` (general/sharpening) and `Role` (run-in, load, deload, test or race).
- **AGG-02 Workout:** gets `Definition` (which `Training-*.md`) and `Variant`, so every workout can be traced back to its definition.
- **Rules:** The detailed rules move to `Plan-rules.md`, and Feature-003 refers to it.
- **The two tests that are switched off** ("The training plan is created when the first goal is set" and "Run longer without race-specific phase and taper") are switched on again when steps 1–8 have been built.

### Order
1. Write `Plan-rules.md` and add the *Variants* table to the definition files.
2. Write definitions for sharpening (5 km race pace and 10 km pace) and `Training-Race.md` (point 2).
3. Update the Feature-003 model and generate the feature.
4. Build the engine. **The test: With 5k-2026's input, the engine must give a plan that resembles 5k-2026.**

---

## 2. Race definition for test races

`Training-Race.md` with **Type: Race** covers all races where the athlete runs as fast as possible over a chosen distance: 5 km, 10 km, half marathon and a manual distance.

- **Standard format:** warm-up + 4 × 20″ strides + the race + cool-down (as in the 5 km test).
- **Pacing:** Expected pace is the predicted time from Feature-006 (VDOT based on the current LT pace). Even distribution. Pace controls the first half, then feel.
- **Placement:** The race takes the place of the week's quality workout. The day before is easy or rest (already exists as a rule).
- **Recovery:** follows the table in Training-Recovery.md, which already has 10 km and half marathon.
- **Assessment:** The result gives an LT proposal (Feature-007).

`Training-5KTest.md` can either become a variant in `Training-Race.md` or stay as it is. The mile test is of type "Speed (test)" and is on the speed day, so it should stay as it is.

---

## 3. Race result: Garmin or manual (Feature-007)

**VIEW-01 "Race result" gets two paths to the same Event:**

| Command | Fields | Leads to |
|---|---|---|
| CMD-01 "Record race result" (manual) | Distance and Finishing time | AGG-01 Race → EVT-01 "Race result recorded" |
| CMD-05 "Record race result from Garmin activity" (new) | Garmin activity | EXT-01 "Garmin Connect" → AGG-01 Race (distance, time and average heart rate from the activity) → EVT-01 |

The Garmin list is the same as in Feature-004: runs from the last 7 days.

**Consequence you need to be aware of:** Without average heart rate, a new LT heart rate cannot be proposed. A manual result therefore gives only a new LT pace, and the LT heart rate stays as it is. That is how it already works for 5 km and the mile. Only a 10 km or half marathon result from Garmin can give a new LT heart rate.

**VIEW-02 "LT proposal"** must also show threshold workouts completed with a Garmin activity (Feature-004 AGG-03). Today it shows only those entered manually.

---

## 4. New feature: Feature-009 "Manage injury status"

**Bounded context:** Athlete Profile

**Purpose:** The athlete states their injury status, so the training plan is adjusted immediately and an injury is not made worse by a plan built for full fitness.

### Elements and flow

| ID | Type | Name | Description |
|---|---|---|---|
| VIEW-01 | UI View | Athlete running profile | Shows injury status, since when and a note. Actor: Athlete |
| CMD-01 | Command | Set injury status | Fields: Status, Note |
| AGG-01 | Aggregate | Athlete | Fields: Injury status, Since, Note |
| EVT-01 | Event | Injury status set | Stimulus to Feature-003 SVC-01 (new EVT-12) |

Flow: VIEW-01 → CMD-01 → AGG-01 → EVT-01. In Feature-003, EVT-01 becomes a new stimulus (EVT-12 "Injury status set") to SVC-01 "Training plan engine".

### Rules

| Status | Meaning for the plan |
|---|---|
| **Healthy** | Full plan. |
| **Niggle** | Speed workouts (Z5) become easy runs. Threshold and tempo use the shortest variant. Long run and weekly volume do not increase. |
| **Returning** (rebuilding) | First week only easy runs and recovery. Volume starts at 60 % of the week before the injury and increases by at most 10 % per week. Threshold and tempo return before speed. Blocks of 3 weeks. |
| **Injured** | No running. All workouts become rest until the status changes. |

In addition:
- **The exception in Feature-003:** A change of injury status recalculates the plan **from today**, not from next Monday. Completed workouts are never changed.
- **Since** is set when the status changes and is used to calculate the rebuilding.
- If the athlete is *Injured* or *Returning* so that the goal is no longer realistic, Goals (Feature-006) shows a warning. The goal is not moved automatically.

### Gherkin scenarios (draft)
```gherkin
Scenario: The athlete reports a niggle
  Given the athlete's injury status is "Healthy"
  When the Athlete performs CMD-01 "Set injury status" with Status "Niggle"
  Then EVT-01 "Injury status set" is recorded
  And the training plan is recalculated from today without Speed workouts

Scenario: The athlete is injured
  Given the athlete's injury status is "Niggle"
  When the Athlete performs CMD-01 "Set injury status" with Status "Injured"
  Then EVT-01 "Injury status set" is recorded
  And all workouts from today are rest

Scenario: Completed workouts are kept
  Given the athlete has completed today's workout
  When the Athlete performs CMD-01 "Set injury status" with Status "Injured"
  Then today's completed workout is not changed
```

### Open questions
1. Should *Injured* postpone or remove the goal, or only warn?
2. How long does rebuilding last before the status automatically becomes *Healthy*, or should the athlete always change it themselves?
3. Should injury status be proposable from Garmin data (e.g. rising heart rate at the same pace)? That is "flag early signs of overload" from CLAUDE.md.

---

## 5. Fields on the athlete (Feature-001 and 002)

The decided answer to Feature-001's question 2 must be corrected. It becomes:

| Where | Kept | Removed |
|---|---|---|
| **Athlete** (Feature-001) | Name, Gender, Birthdate, Height, Weight | PRs, training years, injuries (replaced by injury status in Feature-009) |
| **Running profile** (Feature-002) | LT HR, LT pace, LT1, Max HR, Weekly distance, Available days | Resting heart rate, VO₂max, time per weekday, equipment, access to a running track |

> **Decision:** Height and weight are not used by any rule. Should they also be removed?

---

## 8. The choices in Running Coach's README that are not in the model

The README has 36 choices that the features say nothing about. They fall into four groups:
- **Rule:** Business rules that belong in the model.
- **Temporary:** Disappear when the plan engine has been built.
- **Technical:** Implementation details that stay in the README.
- **Decide:** Require a decision from you.

### Feature-008 and Feature-004 (Garmin)

| # | Choice | Group |
|---|---|---|
| G1 | If Garmin cannot be reached when the key is checked, this gives EVT-03 "Garmin connection failed", and the key is discarded. | Rule |
| G2 | A new key that Garmin rejects is discarded, and the previously connected one is still used. A new one that Garmin accepts replaces the old one. | Rule |
| G3 | After the expiry date, the Garmin list shows "Connect Garmin again" without calling Garmin. If Garmin rejects the key later, no Event is stored. | Rule |
| G4 | If Garmin cannot be reached from the list or CMD-03, the list says so. The athlete can still complete the workout without Garmin. | Rule |
| G5 | "The last 7 days" are today and the 6 days before, by local start time. Only Garmin's running types count. | Rule |
| G6 | CMD-03 for a workout that is already completed is rejected. A Garmin activity can be chosen for only one workout. | Rule |
| G7 | The fields from Garmin: Effort (RPE 1–10), Feel (5 levels), Compliance in %, LT from the activity and the interval types. | Rule |
| G8 | The key is visible ASCII characters without spaces, at most 1024 characters. The expiry date must not have passed. | Rule |
| G9 | The LT proposal shows only entered threshold workouts, not those from Garmin. | Solved in point 3 |

### Feature-003 (training plan)

| # | Choice | Group |
|---|---|---|
| P1 | The engine always calculates from the imported 5k-2026. | Temporary |
| P2 | Stimuli are read in the athlete's streams. `GET /api/training-plan` lets the engine react before the plan is shown. | Technical |
| P3 | From next Monday: days before and days with a completed workout keep their workout. Weeks before keep Volume and Label. | Rule |
| P4 | The steps' zone is derived from the middle of the pace or heart rate, because the imported steps have no zone. | Temporary |
| P5 | With new zones, a step keeps its position in the zone. Heart rate values that are zone boundaries follow along. Other heart rate values keep their percentage of LT heart rate. | Rule |
| P6 | Summary, Note, Splits, Target time and Structure note follow the new numbers. Control rules are not changed. | Rule |
| P7 | Test races are built according to their definition. 10 km and half marathon are not placed. A test race takes the quality workout's place, and the day before is only an easy run or a recovery run. | Rule, solved by point 2 |
| P8 | Recovery after a test race: a quality workout before the first allowed day becomes the week's first easy run. | Rule |
| P9 | Only 5k-2026's own race can really be the primary goal. | Temporary |
| P10 | Blocks, deload and race week are the imported plan's. Label follows the test race. | Temporary |
| P11 | Workouts that the engine places get a fixed ID based on plan, day, type and title. | Technical |
| P12 | The app shows the plan that was most recently updated (one athlete). | Technical |

### Feature-006 (goals)

| # | Choice | Group |
|---|---|---|
| M1 | Plan start is set by the first goal: the Monday after today's date. It is kept when the goal is changed or removed. | Rule |
| M2 | The plan's length is the weeks from Plan start up to and including the goal week. "At least 4 weeks" is counted as at least 28 days. | Rule |
| M3 | "Run longer" has no distance, no predicted time and cannot be chosen directly. A new goal replaces it. | Rule |
| M4 | CMD-01 does not reject a new goal that moves a longer test race into the last 8 weeks. Goals only shows it with a reason. | Decide: reject or warn? |
| M5 | There is no rule that goals and test races must be after today. | Decide |
| M6 | The predicted time uses the LT pace from the latest zones. | Rule |
| M7 | The order of commands when Goals is saved. | Technical |

### Feature-007 (LT after race)

| # | Choice | Group |
|---|---|---|
| L1 | A race is a test race or the primary goal. "Run longer" is not a race. Only races that have been run and have no result can get one. A result cannot be corrected. | Rule |
| L2 | Race result is under Goals. Today shows a reminder from the day after the race. | Rule |
| L3 | LT heart rate is proposed only from 10 km and half marathon. Without a new heart rate, the current one is kept. | Rule. Changed by point 3: requires Garmin |
| L4 | A new proposal replaces a proposal that is waiting. | Rule |
| L5 | Approval is rejected if the zones cannot be calculated from the new LT. | Rule |
| L6 | "The threshold activities of the last weeks" are the last 4 weeks. | Rule |
| L7 | Finishing time and average heart rate must be whole numbers above 0. | Rule |
| L8 | The plan is recalculated from next Monday after an approved LT. | Rule (partly in the model via stimuli) |

**In total:**
- 26 rules must go into the model.
- 5 are temporary and disappear with the plan engine.
- 4 are technical and stay in the README.
- 2 require a decision (M4 and M5).
- G9 is solved by point 3, and P7 and L3 are changed by points 2 and 3.
