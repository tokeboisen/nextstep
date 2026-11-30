```yaml
id: Feature-003
use_case: Calculate training plan
bounded_context: Coaching
product: Running Coach
source: models/Feature-003-calculate-training-plan.drawio
semantics: event-modeling-semantik.md
version: 39
status: draft
created: 2026-10-27
```

# Use case: Calculate training plan

## 1. Purpose

Creates the training plan when the athlete sets a goal, and recalculates pace, HR and distance when the goals or the athlete running profile are updated

## 2. Actors

| Actor | UI Views |
|---|---|
| – | – |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| EVT-08 | Event | Athlete zones calculated | 1 | 1 | – |
| EVT-06 | Event | Weekly distance set | 1 | 2 | – |
| EVT-07 | Event | Available days set | 1 | 3 | – |
| EVT-09 | Event | Primary goal set | 1 | 4 | – |
| EVT-10 | Event | Test races planned | 1 | 5 | – |
| EVT-11 | Event | Primary goal removed | 1 | 6 | – |
| EVT-12 | Event | Plan start set | 1 | 7 | – |
| EVT-13 | Event | Weekly distance calculated | 1 | 8 | – |
| SVC-01 | Application Service | Training plan engine | 2 | 3 | – |
| CMD-01 | Command | Calculate workouts | 3 | 3 | – |
| CMD-02 | Command | Plan blocks and weeks | 3 | 4 | – |
| AGG-02 | Aggregate | Workout | 4 | 3 | – |
| AGG-03 | Aggregate | Training plan | 4 | 4 | – |
| EVT-02 | Event | Training plan updated | 5 | 3 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| EVT-08 | Feature-002 Manage athlete running profile | EVT-05 Athlete zones calculated |
| EVT-06 | Feature-002 Manage athlete running profile | EVT-03 Weekly distance set |
| EVT-07 | Feature-002 Manage athlete running profile | EVT-04 Available days set |
| EVT-09 | Feature-006 Manage goals | EVT-02 Primary goal set |
| EVT-10 | Feature-006 Manage goals | EVT-03 Test races planned |
| EVT-11 | Feature-006 Manage goals | EVT-04 Primary goal removed |
| EVT-12 | Feature-006 Manage goals | EVT-06 Plan start set |
| EVT-13 | Feature-002 Manage athlete running profile | EVT-06 Weekly distance calculated |

### Descriptions

| ID | Description |
|---|---|
| SVC-01 | Creates the training plan when the first primary goal is set. Recalculates all workouts from the next Monday and forward, for all steps in each workout, when the goals or the running profile change. |
| CMD-01 | - Creates the complete plan when the first primary goal is set - Updates the complete plan when the running profile is changed - Updates the complete plan when goals are changed |
| CMD-02 | Plans the blocks and weeks of the training plan: phases, deload weeks, test race weeks and the race week. |
| AGG-02 | A workout in the training plan: what the athlete is to run on a given day, with the steps of its activity structure. |
| EVT-02 | Recorded both when the training plan is created and when it is updated. |

## 4. Flows

| From | To |
|---|---|
| SVC-01 Training plan engine | CMD-01 Calculate workouts |
| CMD-01 Calculate workouts | AGG-02 Workout |
| AGG-02 Workout | EVT-02 Training plan updated |
| EVT-06 Weekly distance set | SVC-01 Training plan engine |
| EVT-07 Available days set | SVC-01 Training plan engine |
| EVT-08 Athlete zones calculated | SVC-01 Training plan engine |
| EVT-09 Primary goal set | SVC-01 Training plan engine |
| EVT-10 Test races planned | SVC-01 Training plan engine |
| EVT-11 Primary goal removed | SVC-01 Training plan engine |
| EVT-12 Plan start set | SVC-01 Training plan engine |
| EVT-13 Weekly distance calculated | SVC-01 Training plan engine |
| SVC-01 Training plan engine | CMD-02 Plan blocks and weeks |
| CMD-02 Plan blocks and weeks | AGG-03 Training plan |
| AGG-03 Training plan | EVT-02 Training plan updated |

## 5. Data

### AGG-02 Workout (CMD-01 → EVT-02)

| Field |
|---|
| Training plan |
| Week |
| Day |
| Type |
| Definition |
| Variant |
| Title |
| Level |
| Purpose |
| Summary |
| Total time |
| Distance |
| Pace |
| HR |
| Control rules |
| Splits |
| Structure note |
| Steps (many) |
| Steps › Number |
| Steps › Kind |
| Steps › Duration |
| Steps › Repeat |
| Steps › Zone |
| Steps › Target |
| Steps › Pace |
| Steps › HR |
| Steps › Note |

### AGG-03 Training plan (CMD-02 → EVT-02)

| Field |
|---|
| Primary goal |
| Start |
| Blocks (many) |
| Blocks › Number |
| Blocks › Name |
| Weeks (many) |
| Weeks › Number |
| Weeks › Block |
| Weeks › Phase |
| Weeks › Role |
| Weeks › Volume |
| Weeks › Deload |
| Weeks › Race |
| Weeks › Label |
| Footnote |
| Closing message |
| Quality report |
| Quality report › Checks |
| Quality report › Repairs |
| Quality report › Notes |
| Quality report › Intensity distribution |

## 6. User stories

No user stories.

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Training plan engine | EVT-06, EVT-07, EVT-08, EVT-09, EVT-10, EVT-11, EVT-12, EVT-13 | CMD-01, CMD-02 | EVT-02 |

### Rules

- Pace and HR come from the athlete's current zones (Feature-002), never from the target form. Every workout and every step gets both pace and HR. One of them is the step's target; the other is control. When pace or HR cannot be a target (e.g. sprints, short repetitions or walking), the expected level is given as text. (CMD-01)
- Workouts are only built from session types with a definition, and their type matches the focus of the day (Feature-002, CMD-03). Recovery days are rest or an optional recovery run in the recovery zone (Training-Recovery.md). (CMD-01)
- The steps of a workout are its activity steps, numbered in their order. A repeat never contains another repeat. (AGG-02)
- The training plan runs from Plan start to the primary goal (Manage goals) and is built from the training paradigm: blocks, deload weeks and workouts from the definitions. A plan is at least 4 weeks. (CMD-01)
- A test race takes the place of the quality workout of its week, and the day before it is easy or rest. The primary goal is the last workout of the plan. (CMD-01)
- After a test race and after the primary goal the training plan has recovery as defined in Training-Recovery.md for the distance: recovery days first, then no quality workout until the number of days given for the distance has passed. (CMD-01)
- The start volume is locked when the plan is first built and only changes with a new Plan start, a new primary goal or a weekly distance the athlete enters (EVT-06). A calculated weekly distance (EVT-13) never raises the plan; when the athlete has run less than planned in the latest complete weeks, the weeks from next Monday are built from it (Plan-rules.md, R-20 and R-27). (SVC-01, CMD-02)
- A recalculation starts the next Monday; the current week is not changed, except when the injury status changes. Completed and past workouts are never changed. When Plan start moves (EVT-12), the weeks before the old Plan start are new and are built from the new Plan start, also the current week when Plan start is today; workouts before the new Plan start are no longer part of the plan. (SVC-01)
- A workout holds the actual workout and its steps. Every step has a zone, a pace and an HR from the athlete's current zones. Zones, weekly distance and available days belong to the athlete running profile (Feature-002) and are read from there; they are not stored on the workout. (AGG-02)
- The Training plan engine performs CMD-02 "Plan blocks and weeks" and CMD-01 "Calculate workouts" together: CMD-02 plans the blocks and weeks (phases, deload weeks, test race weeks and the race week), and CMD-01 calculates the workouts in them. Both lead to EVT-02 "Training plan updated". (SVC-01, CMD-02, AGG-03)
- With the standard goal "Run longer" (Feature-006) the plan has no race-specific phase and no taper. The long run and the weekly volume increase progressively and conservatively to a realistic level for the athlete by the goal's date. (SVC-01, EVT-11)
- If one save records several Events that trigger SVC-01, the training plan is calculated once, after the last of them. When the primary goal is removed, the training plan is calculated after the default goal "Run longer" has been set (Manage goals). (SVC-01)
- Each workout has its own ID. Completion belongs to the workout (Feature-004), so a day can have several workouts, and a recalculation keeps the completions. (CMD-01)
- The blocks, weeks, weekly volume, choice of workouts and variants, warm-up and cool-down follow the rules in TrainingParadigme/Plan-rules.md (R-01 to R-99). Each workout records the definition (Training-*.md) and the variant it is built from, and each week its phase (general or sharpening) and its role (run-in, load 1–3, deload or race week). (CMD-01, CMD-02)
- Every calculated training plan is checked against the training paradigm with the paradigm checks in Plan-rules.md (K-01 to K-27). A requirement that fails is repaired in the order of R-96, and the training plan always gets a quality report with the result of each check, the repairs, the notes and the distribution of km on zones per week. (CMD-01, CMD-02)
- The solution covers running only for now. Workouts have no strength training. (CMD-01, AGG-02)
- Without consent to health data (Manage health data consent), SVC-01 does not calculate the training plan; the plan stays as it was and is shown without HR targets. (SVC-01)

```gherkin
Scenario: The training plan is updated when the zones change
  Given EVT-08 "Athlete zones calculated" has been recorded with new zones
  When SVC-01 "Training plan engine" reacts
  Then CMD-01 "Calculate workouts" is performed
  And EVT-02 "Training plan updated" is recorded

Scenario: The training plan is created when the first goal is set
  Given there is no training plan
  When EVT-09 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027 and Plan start Monday 2 November 2026
  Then SVC-01 "Training plan engine" performs CMD-01 "Calculate workouts"
  And the training plan runs from Monday 2 November 2026 to Saturday 23 January 2027
  And EVT-02 "Training plan updated" is recorded

Scenario: The plan is recalculated when Plan start moves
  Given the training plan runs from Monday 16 November 2026 to Saturday 23 January 2027
  When EVT-12 "Plan start set" has been recorded on Monday 9 November 2026 with Monday 9 November 2026
  Then SVC-01 "Training plan engine" performs CMD-02 "Plan blocks and weeks" and CMD-01 "Calculate workouts"
  And the training plan runs from Monday 9 November 2026 with workouts in the week of 9 November 2026
  And EVT-02 "Training plan updated" is recorded

Scenario: The plan is recalculated when the primary goal is removed
  Given EVT-11 "Primary goal removed" has been recorded
  When SVC-01 "Training plan engine" reacts
  Then CMD-02 "Plan blocks and weeks" and CMD-01 "Calculate workouts" are performed
  And EVT-02 "Training plan updated" is recorded for the goal "Run longer"
```

## 8. Integrations

| ID | System | API View | Incoming Command | Outgoing Event |
|---|---|---|---|---|
| – | – | – | – | – |

### Responses

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### API Views

| ID | Name | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

## 9. Views

| ID | Name | Fed by | Triggers |
|---|---|---|---|
| – | – | – | – |

```gherkin
Scenario: A test race replaces the quality workout of its week
  Given EVT-10 "Test races planned" has been recorded with One mile on Tuesday 1 December 2026
  When SVC-01 "Training plan engine" performs CMD-01 "Calculate workouts"
  Then Tuesday 1 December 2026 is the one-mile test race (Training-Race.md) instead of the Speed workout
  And Wednesday 2 December 2026 is a recovery day
```

## 10. Validation and open questions

### Resolved in version 39

| # | Question | Resolution |
|---|---|---|
| 1 | **From today or from next week:** SVC-01 recalculates the workouts from today, but the current training plan recalculates paces from the week after a test. Which applies? | From next Monday; the current week is not changed. Exception: a change in injury status recalculates from today. |
| 2 | **Completed activities:** Are completed activities (Feature-004) left unchanged when the training plan is recalculated, and does completion survive an update? | Completed and past workouts are never changed by a recalculation. Long term, completion is stored on the Workout in the training plan (Feature-004). |
| 3 | **Changed goals:** CMD-01 also updates the training plan when the goals change, but no use case sets goals (race, date, distance). Is a use case missing? The description also lacks a word: "Updates the complete plan goals are changed" should probably be "when goals are changed". | Goals are set in the use case Manage goals (Feature-006): a primary goal and test races. EVT-02 "Primary goal set" and EVT-03 "Test races planned" start this use case, and the description now says "when goals are changed". Version 33: EVT-06 "Plan start set" also starts it (EVT-12). |
| 4 | **Creating the training plan:** No use case creates the training plan; today it is built by hand from the training paradigm (blocks, deload weeks, tests and workouts from the definitions), and the week volume is the sum of the workouts' distances without recovery runs. Should "Create training plan" be modelled? | Yes, as part of this use case, which is renamed Calculate training plan: the training plan is created when the first primary goal is set and recalculated when goals or the running profile change. EVT-02 "Training plan updated" is recorded in both cases. |
| 5 | **The fields of a workout:** In the current app a workout has type, title, time, distance, pace, HR, summary, purpose, Garmin steps, control rules, level, strength, Garmin note and splits. Should Workout have these fields instead of Zones, Weekly distance and Available days? | Version 21: the athlete running profile holds zones, weekly distance and available days (Feature-002). The workout holds the actual workout and its steps, and every step has a zone, a pace and an HR. |
| 6 | **Planned and completed activity:** Garmin calls the run that is recorded an activity. Is Activity in the training plan the same thing? | No (version 26). Activity is renamed Planned activity: what the athlete is to run. The run that Garmin records is a Completed activity, which the athlete chooses when completing a planned activity (Feature-004). |
| 7 | **Garmin terminology:** Garmin Connect calls the plan the athlete follows a training plan. Should the schedule use Garmin's term? | Yes (version 27). Schedule is renamed Training plan in all names and texts: the bounded context Training Plan, the use case Calculate training plan, SVC-01 "Training plan engine", EVT-02 "Training plan updated", AGG-03 "Training plan" and the field Training plan on Planned activity. CMD-02 is renamed "Plan blocks and weeks". |
| 8 | **Workout:** Garmin Connect calls what the athlete is to run on a given day a workout and the run it records an activity. Should Planned activity use Garmin's term? | Yes (version 28). Planned activity is renamed Workout in all names and texts, and activity is renamed workout where it means what the athlete is to run. Completed activity, Garmin activity, Garmin activity ID and Activity type keep their names, as Garmin calls the recorded run an activity. |
| 9 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 29: one calculation per save (B6) and a workout ID (B2). Version 32: SVC-01 always builds blocks, weeks and workouts from the rules in TrainingParadigme/Plan-rules.md; the first version, which recalculated the imported training plan, has been removed. |
| 10 | **Strength training:** Workouts in the current program have strength A or B. Is strength training part of the solution? | No (version 30). The solution covers running only for now, so strength training has been removed. |
| 11 | **The engine builds the training plan:** Version 31: When does SVC-01 build the training plan from the rules in Plan-rules.md, and when does it keep recalculating the imported 5k-2026? | Version 32: SVC-01 always builds the training plan from the rules in Plan-rules.md, both when the first primary goal is set and on every recalculation. The imported training plan 5k-2026 has been removed from the solution: it was only an example of a plan and does not influence the engine; the requirements in Plan-rules.md take precedence. A training plan needs a primary goal, zones and available days (Feature-002, Feature-006); until the athlete has them, there is no training plan. Open decisions in Plan-rules.md use the proposed values until they are decided. |
| 12 | **Names after Garmin:** Workouts are described with Garmin's names (Garmin setup, Garmin steps, Garmin target and Garmin note), although only imports come from Garmin. Should the training plan use its own names? | Version 34: yes. Only imports from Garmin are named after Garmin. The steps are the activity steps of the workout's activity structure, a step has a Target, and a workout has a Structure note. The optional run in the recovery zone is a recovery run of the type Recovery, and a secondary session is always a recovery run. |
| 13 | **The coach owns the plan:** Which system builds the training plan when NextStep is split into Administration, Athlete and Coach? | Version 38: Coach. The use case moves from Training to Coaching. The stimuli arrive from the Athlete app on the event river, and EVT-02 "Training plan updated" is published back, so Training shows the plan. |

### Still open

None.
