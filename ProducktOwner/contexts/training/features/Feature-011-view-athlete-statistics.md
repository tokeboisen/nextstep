```yaml
id: Feature-011
use_case: View athlete statistics
bounded_context: Training
product: Running Coach
source: models/Feature-011-view-athlete-statistics.drawio
semantics: event-modeling-semantik.md
version: 5
status: draft
created: 2026-11-09
```

# Use case: View athlete statistics

## 1. Purpose

For the athlete: see how well the training plan is followed, the planned and the run distance per week, and the weekly training load, so the athlete can see the progress and early signs of overload.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Statistics | 1 | 1 | Athlete |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | Shows plan compliance, the planned and the run km per week, and the weekly training load from the training plan (Calculate training plan) and the completed workouts (Complete workout). |

## 4. Flows

| From | To |
|---|---|
| – | – |

## 5. Data

No Aggregates.

## 6. User stories

No user stories.

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- Statistics is the tab "Statistics" in the bottom menu, to the right of "Goals". The UI is in English. The view only shows information; it performs no command. (VIEW-01)
- Plan compliance covers the workouts of the training plan up to and including today. Recovery runs are optional and are not counted, as in the week volume. A workout counts as completed when Complete workout has recorded "Workout completed" or "Workout completed with Garmin activity" and the completion has not been undone. (VIEW-01)
- The run km of a completed workout is the distance of its Completed activity (from Garmin or entered by the athlete). A completed workout without a distance counts with its planned distance, and the view says how many workouts that applies to. The planned km of a week is the week's volume in the training plan. Weeks after the current week show only the planned km. (VIEW-01)
- The training load of a workout completed with a Garmin activity is the activity's Training load. For other completed workouts it is estimated as the duration in minutes times the intensity factor of the workout type: Recovery 1.0, Easy 1.5, Long run 1.5, Tempo 2.5, Threshold 3.0, Speed 3.0, Test race and Race 3.5. The duration is the entered Duration, otherwise the planned total time. Estimated load is shown apart from Garmin's in the chart. (VIEW-01)
- Early signs of overload: when the training load of the last 7 days is more than 1.3 times the average of the last 28 days per 7 days, the view shows a warning with the fatigue rules from the training paradigm (cut recovery runs first, then Sunday volume; quality workouts are protected). The warning is only shown when the training plan has run for at least 28 days, as the average is otherwise too short to compare with. The load of a workout counts on its date in the training plan. (VIEW-01)
- Without consent to health data (Manage health data consent), VIEW-01 shows only the planned km per week and says that the health features are paused. (VIEW-01)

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
| VIEW-01 | Statistics | (starting point) | – |

**VIEW-01:** At the top, plan compliance with three figures: Workouts (completed of planned), Distance (run km of planned km) and Quality workouts (completed of planned Speed, Threshold, Tempo and Long run workouts). Then a chart with the planned and the run km for each week of the plan, and a chart with the training load for each week. The current week, deload weeks, test race weeks and the race week are marked as in the tab "Plan". Without a training plan the view says that statistics are shown when there is a training plan.

```gherkin
Scenario: Plan compliance
  Given the training plan has 8 workouts up to and including today, not counting recovery runs
  And 6 of them are completed, and 3 of the 4 quality workouts are completed
  When the athlete opens VIEW-01 "Statistics"
  Then Workouts shows 6 of 8 (75 %)
  And Quality workouts shows 3 of 4 (75 %)

Scenario: Planned and run km per week
  Given week 2 has a planned volume of 32 km
  And the completed workouts in week 2 have Completed activities of 10.2 km, 8.0 km and 12.5 km
  When the athlete opens VIEW-01 "Statistics"
  Then week 2 shows 32 km planned and 30.7 km run

Scenario: Estimated training load without Garmin
  Given a Tempo workout is completed without a Garmin activity with the Duration 40 minutes
  When the athlete opens VIEW-01 "Statistics"
  Then the workout counts with an estimated training load of 100 in its week
  And the load is shown as estimated

Scenario: Early signs of overload
  Given the training plan has run for at least 28 days
  And the training load of the last 7 days is 420
  And the training load of the last 28 days is 1200
  When the athlete opens VIEW-01 "Statistics"
  Then a warning about early signs of overload is shown

Scenario: Statistics without a training plan
  Given the athlete has no training plan
  When the athlete opens VIEW-01 "Statistics"
  Then the view says that statistics are shown when there is a training plan
```

## 10. Validation and open questions

### Resolved in version 5

| # | Question | Resolution |
|---|---|---|
| 1 | **A view that only shows information:** VIEW-01 performs no command, and no Event takes the athlete there. Is a UI View without arrows allowed? | Yes. The semantics now allow an information view: a UI View without arrows that the actor opens and that only shows information (rule 12). The Events it reads are named in its description. |
| 2 | **Training load without Garmin:** Only workouts completed with a Garmin activity have a Training load. How is the load of other completed workouts counted? | It is estimated as the duration times an intensity factor for the workout type and shown as estimated. The factors are initial values and are adjusted when there is data to compare with Garmin's load. |

### Still open

None.
