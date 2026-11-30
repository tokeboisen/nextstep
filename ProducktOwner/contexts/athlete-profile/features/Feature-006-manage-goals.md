```yaml
id: Feature-006
use_case: Manage goals
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-006-manage-goals.drawio
semantics: event-modeling-semantik.md
version: 16
status: draft
created: 2026-10-28
```

# Use case: Manage goals

## 1. Purpose

The athlete sets a primary goal and plans test races, so the training plan is built towards the goal and LT can be updated from the races along the way.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Goals | 1 | 2 | Athlete |
| CMD-01 | Command | Set primary goal | 2 | 1 | – |
| CMD-02 | Command | Plan test races | 2 | 2 | – |
| CMD-03 | Command | Remove primary goal | 2 | 3 | – |
| CMD-05 | Command | Set plan start | 2 | 4 | – |
| AGG-01 | Aggregate | Goal | 3 | 1 | – |
| AGG-02 | Aggregate | Goal | 3 | 2 | – |
| AGG-03 | Aggregate | Goal | 3 | 3 | – |
| AGG-04 | Aggregate | Goal | 3 | 4 | – |
| EVT-02 | Event | Primary goal set | 4 | 1 | – |
| EVT-03 | Event | Test races planned | 4 | 2 | – |
| EVT-04 | Event | Primary goal removed | 4 | 3 | – |
| EVT-06 | Event | Plan start set | 4 | 4 | – |
| SVC-01 | Application Service | Set default goal | 5 | 3 | – |
| CMD-04 | Command | Set primary goal | 6 | 3 | – |
| EVT-05 | Event | Primary goal set | 7 | 3 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | Shows the primary goal, the planned test races and the length of the plan in weeks. Test races are listed by date with the weeks between them and to the primary goal. |
| CMD-01 | Set the default "Run longer" goal |
| CMD-02 | Adds, moves or removes test races (One mile, 5 km, 10 km or Half marathon) with a date. |
| CMD-05 | Sets the Monday the training plan starts. |
| AGG-01 | The athlete's primary goal and the test races towards it. |
| AGG-02 | The athlete's primary goal and the test races towards it. |
| AGG-03 | The athlete's primary goal and the test races towards it. |
| AGG-04 | The athlete's primary goal and the test races towards it. |
| CMD-04 | Set the default "Run longer" goal |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Goals | CMD-01 Set primary goal |
| VIEW-01 Goals | CMD-02 Plan test races |
| CMD-01 Set primary goal | AGG-01 Goal |
| AGG-01 Goal | EVT-02 Primary goal set |
| CMD-02 Plan test races | AGG-02 Goal |
| AGG-02 Goal | EVT-03 Test races planned |
| VIEW-01 Goals | CMD-03 Remove primary goal |
| CMD-03 Remove primary goal | AGG-03 Goal |
| AGG-03 Goal | EVT-04 Primary goal removed |
| EVT-04 Primary goal removed | SVC-01 Set default goal |
| SVC-01 Set default goal | CMD-04 Set primary goal |
| CMD-04 Set primary goal | EVT-05 Primary goal set |
| VIEW-01 Goals | CMD-05 Set plan start |
| CMD-05 Set plan start | AGG-04 Goal |
| AGG-04 Goal | EVT-06 Plan start set |

## 5. Data

### AGG-01 Goal (CMD-01 → EVT-02)

| Field |
|---|
| Primary goal |
| Primary goal › Distance |
| Primary goal › Date |
| Primary goal › Plan start |
| Primary goal › Target time |

### AGG-02 Goal (CMD-02 → EVT-03)

| Field |
|---|
| Test races (many) |
| Test races › Distance |
| Test races › Date |

### AGG-03 Goal (CMD-03 → EVT-04)

| Field |
|---|
| Primary goal |

### CMD-05 Set plan start (VIEW-01 → AGG-04)

| Field |
|---|
| Plan start |

### AGG-04 Goal (CMD-05 → EVT-06)

| Field |
|---|
| Plan start |

## 6. User stories

### US-01: Set primary goal (CMD-01 → EVT-02)

As an athlete I want to set my primary goal, so that my training plan is built towards the race that matters most to me.

```gherkin
Scenario: The athlete sets a primary goal
  Given the athlete has no primary goal
  When the athlete performs CMD-01 "Set primary goal" on Wednesday 28 October 2026 with 5 km on Saturday 23 January 2027
  Then Plan start is Monday 2 November 2026
  And EVT-02 "Primary goal set" is recorded

Scenario: A plan shorter than 4 weeks is rejected
  Given Plan start is Monday 2 November 2026
  When the athlete performs CMD-01 "Set primary goal" with 5 km on Saturday 21 November 2026
  Then CMD-01 is rejected because the plan is shorter than 4 weeks
  And no event is recorded

Scenario: A distance in km must be whole km
  Given the athlete has no primary goal
  When the athlete performs CMD-01 "Set primary goal" with a distance in km of 7.5 on Saturday 23 January 2027
  Then CMD-01 is rejected because the distance must be a whole number of km from 1 to 100
  And no event is recorded

Scenario: The athlete sets an ultra race as the primary goal
  Given the athlete has no primary goal
  When the athlete performs CMD-01 "Set primary goal" with a distance in km of 100 on Saturday 12 June 2027
  Then EVT-02 "Primary goal set" is recorded with 100 km

Scenario: The athlete sets a marathon as the primary goal
  Given the athlete has no primary goal
  When the athlete performs CMD-01 "Set primary goal" with Marathon on Sunday 18 April 2027
  Then EVT-02 "Primary goal set" is recorded with Marathon
```

### US-02: Plan test races (CMD-02 → EVT-03)

As an athlete I want to plan test races before my primary goal, so that I can see my progress and my LT can be updated from the results.

```gherkin
Scenario: The athlete plans a test race
  Given EVT-02 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027
  When the athlete performs CMD-02 "Plan test races" with One mile on Tuesday 3 November 2026 and One mile on Tuesday 1 December 2026
  Then EVT-03 "Test races planned" is recorded

Scenario: Test races too close are rejected
  Given EVT-02 "Primary goal set" has been recorded with 5 km on Saturday 23 January 2027
  When the athlete performs CMD-02 "Plan test races" with 10 km on Sunday 3 January 2027
  Then CMD-02 is rejected because there are less than 28 days to the primary goal
  And no event is recorded

Scenario: A longer test race in the last 8 weeks is rejected
  Given the primary goal is 5 km on 1 June
  When the athlete performs CMD-02 "Plan test races" with a Half marathon on 1 May
  Then no Event is recorded
  And the reason is shown

Scenario: A longer test race early in the plan
  Given the primary goal is 5 km on 1 June
  When the athlete performs CMD-02 "Plan test races" with a Half marathon on 1 March
  Then EVT-03 "Test races planned" is recorded
```

### US-03: Remove primary goal (CMD-03 → EVT-04)

As an athlete I want to remove my primary goal, so that I can keep training without a race when my plans change.

```gherkin
Scenario: The athlete removes the primary goal
  Given the primary goal is 10 km on 1 September
  When the athlete performs CMD-03 "Remove primary goal"
  Then EVT-04 "Primary goal removed" is recorded
  And the primary goal is "Run longer" on 1 September
```

### US-04: Set plan start (CMD-05 → EVT-06)

As an athlete I want to choose when my training plan starts, so that it fits when I am ready to begin.

```gherkin
Scenario: The athlete sets Plan start
  Given the primary goal is 5 km on Saturday 23 January 2027 and Plan start is Monday 16 November 2026
  When the athlete performs CMD-05 "Set plan start" on Monday 9 November 2026 with Monday 9 November 2026
  Then EVT-06 "Plan start set" is recorded
  And Plan start is Monday 9 November 2026

Scenario: Plan start in the past or not on a Monday is rejected
  Given today is Wednesday 11 November 2026
  When the athlete performs CMD-05 "Set plan start" with Monday 9 November 2026 or Tuesday 17 November 2026
  Then CMD-05 is rejected because Plan start must be a Monday on or after today
  And no event is recorded

Scenario: Plan start that makes the plan shorter than 4 weeks is rejected
  Given the primary goal is 5 km on Saturday 5 December 2026
  When the athlete performs CMD-05 "Set plan start" with Monday 16 November 2026
  Then CMD-05 is rejected because the plan is shorter than 4 weeks
  And no event is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Set default goal | EVT-04 | CMD-04 | EVT-05 |

### Rules

- The athlete has at most one primary goal. Its distance is One mile, 5 km, 10 km, Half marathon, Marathon or a distance in km entered by the athlete (Distance in km is then required and a whole number of km from 1 to 100, so ultra races are included). The plan is built for that distance; the definition of the race and its distance group are in TrainingParadigme/Workouts/Training-Race.md. A new primary goal replaces the old one. (CMD-01, AGG-01)
- The plan starts the Monday after the goal is first set (Plan start), unless the athlete has set Plan start with CMD-05. A plan is at least 4 weeks: the date of the primary goal is at least 28 days after Plan start. Otherwise CMD-01 is rejected with the reason. (CMD-01, AGG-01)
- Test races can only be planned when there is a primary goal. A test race is One mile, 5 km, 10 km or Half marathon, and its date is on or after Plan start. (CMD-02, AGG-02)
- There are at least 28 days between two test races, and at least 28 days from the last test race to the primary goal. Otherwise CMD-02 is rejected with the reason. (CMD-02, AGG-02)
- If a new date of the primary goal leaves less than 28 days after the last test race, CMD-01 is rejected; the athlete moves or removes the test race first. (CMD-01)
- Plan start is a Monday on or after today. When there is a primary goal, the plan must still be at least 4 weeks (the goal is at least 28 days after Plan start), and no test race may be before Plan start. Otherwise CMD-05 is rejected with the reason, and the athlete moves the goal or the test race first. Without a primary goal, Plan start is used when the first goal is set. (CMD-05, AGG-04)
- When the athlete saves a new Plan start together with other changes, CMD-05 is performed first if Plan start moves earlier and last if it moves later, so each command is checked against data that already holds. (VIEW-01, CMD-05)
- EVT-02 "Primary goal set", EVT-03 "Test races planned" and EVT-06 "Plan start set" make the Training plan engine calculate the training plan (Calculate training plan): it is created when the first goal is set and recalculated when the primary goal, the test races or Plan start change. (EVT-02, EVT-03, EVT-06)
- A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. In the last 8 weeks (the race-specific phase and the taper) a test race is the goal distance or shorter, so it also works as race-specific training. Otherwise CMD-02 is rejected with the reason. (CMD-02)
- The primary goal can have a target time. It is optional and only shown in VIEW-01 next to the predicted time from the current LT pace. It is never used to calculate paces; they always come from the current zones. (CMD-01, VIEW-01)
- When the primary goal is removed, the standard goal "Run longer" becomes the primary goal. "Run longer" is a generic goal without a race distance; it keeps the date of the removed goal, so the timeframe is the same. The planned test races stay. "Run longer" cannot be removed; it is replaced when the athlete sets a new primary goal with CMD-01. (CMD-03, EVT-04)
- EVT-04 "Primary goal removed" makes the Training plan engine recalculate the plan towards "Run longer" (Calculate training plan). (EVT-04)
- The predicted time from the current LT pace is the time that gives that LT pace with the VDOT formula in Approve LT after race (Feature-007), rounded to whole seconds. (CMD-01)
- Goals is the tab "Goals" in the bottom menu. The UI is in English. (VIEW-01)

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
| VIEW-01 | Goals | (starting point) | CMD-01, CMD-02, CMD-03, CMD-05 |

**VIEW-01:** The athlete chooses the distance of the primary goal (One mile, 5 km, 10 km, Half marathon, Marathon or a distance in whole km) and its date, and adds, moves or removes test races (One mile, 5 km, 10 km or Half marathon) with a date, and chooses Plan start: a Monday from today on. Dates that break the rules are shown with the reason before the athlete saves. The button "Generate new plan" saves: each command is performed if there are changes, and the athlete is told that the training plan is being calculated.

## 10. Validation and open questions

### Resolved in version 16

| # | Question | Resolution |
|---|---|---|
| 1 | **Test race longer than the goal:** Can a test race be longer than the primary goal (e.g. a half marathon as a test race for a 5 km goal), or must it be the same distance or shorter? | Version 4: yes, but only more than 8 weeks before the goal. In the race-specific phase and the taper a test race is the goal distance or shorter. |
| 2 | **Target time:** Should the primary goal also have a target time? Paces always come from the current zones, so a target time would only be shown, not used for the training plan. | Version 4: yes, optional. It is only shown next to the predicted time from the current LT pace and never used for paces. |
| 3 | **Removing the primary goal:** What happens to the training plan and the test races if the athlete removes the primary goal without setting a new one? | Version 4: the standard goal "Run longer" becomes the primary goal with the same date, and the plan is recalculated with a progressive, realistic increase of endurance by that date (CMD-03, Feature-003). |
| 4 | **Views the athlete opens:** Does an Event lead to VIEW-01 "Goals"? | No (version 5). The athlete opens VIEW-01 "Goals" and is not taken there by an Event, so it has no incoming arrow. An Event only leads to a view when the athlete is taken there automatically. |
| 5 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 12: the predicted time with the VDOT formula (B12); the tab "Goals" and an English UI (B4). |
| 6 | **Choosing Plan start:** Plan start is set by the first goal and cannot be changed. Can the athlete choose when the plan starts? | Version 13: yes, with CMD-05 "Set plan start". Plan start is a Monday on or after today, because the plan is built in weeks from Monday, and the plan must still be at least 4 weeks with no test race before Plan start. |

### Still open

None.
