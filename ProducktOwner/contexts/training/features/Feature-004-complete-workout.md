```yaml
id: Feature-004
use_case: Complete workout
bounded_context: Training
product: Running Coach
source: models/Feature-004-complete-workout.drawio
semantics: event-modeling-semantik.md
version: 29
status: draft
created: 2026-10-28
```

# Use case: Complete workout

## 1. Purpose

For the athlete: see the training plan – today, a week or a single workout with everything needed to set it up in Garmin and run it – and mark workouts as completed with what was actually run: entered by hand, uploaded as a Garmin activity file or chosen from Garmin Connect, so the athlete can follow the training plan and see the progress of each week.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01, VIEW-03, VIEW-05, VIEW-04, VIEW-06 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Training plan | 1 | 1 | Athlete |
| VIEW-03 | UI View | Training plan | 1 | 3 | Athlete |
| CMD-01 | Command | Mark workout completed | 2 | 1 | – |
| CMD-03 | Command | Complete with Garmin activity | 2 | 2 | – |
| CMD-02 | Command | Undo workout completion | 2 | 3 | – |
| CMD-05 | Command | Complete with activity file | 2 | 4 | – |
| AGG-01 | Aggregate | Workout | 3 | 1 | – |
| EXT-01 | External System | Garmin Connect | 3 | 2 | – |
| AGG-02 | Aggregate | Workout | 3 | 3 | – |
| AGG-05 | Aggregate | Completed activity | 3 | 4 | – |
| EVT-02 | Event | Workout completed | 4 | 1 | – |
| AGG-03 | Aggregate | Completed activity | 4 | 2 | – |
| EVT-03 | Event | Workout completion undone | 4 | 3 | – |
| EVT-06 | Event | Workout completed with activity file | 4 | 4 | – |
| VIEW-05 | UI View | Manual complete workout | 5 | 1 | Athlete |
| EVT-04 | Event | Workout completed with Garmin activity | 5 | 2 | – |
| CMD-04 | Command | Set completed activity details | 6 | 1 | – |
| VIEW-04 | UI View | Completed activity | 6 | 2 | Athlete |
| AGG-04 | Aggregate | Completed activity | 7 | 1 | – |
| EVT-05 | Event | Workout completed manually | 8 | 1 | – |
| VIEW-06 | UI View | Manually completed activity | 9 | 1 | Athlete |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| AGG-01 | A workout in the training plan: what the athlete is to run on a given day, with the steps of its activity structure. |
| EXT-01 | Garmin Connect Personal API. It can only read: the athlete's activities, the workouts performed in them and the heart rate zones. |
| AGG-02 | A workout in the training plan: what the athlete is to run on a given day, with the steps of its activity structure. |
| AGG-05 | A run the athlete has completed for a workout: entered by hand, uploaded as an activity file (FIT or TCX) or chosen from Garmin Connect. |
| AGG-03 | A run the athlete has completed for a workout: entered by hand, uploaded as an activity file (FIT or TCX) or chosen from Garmin Connect. |
| VIEW-05 | The user adds activity details |
| VIEW-04 | Shows the Completed activity from Garmin Connect or from an activity file. |
| AGG-04 | A run the athlete has completed for a workout: entered by hand, uploaded as an activity file (FIT or TCX) or chosen from Garmin Connect. |
| VIEW-06 | Shows relevant activity information |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Training plan | CMD-01 Mark workout completed |
| CMD-01 Mark workout completed | AGG-01 Workout |
| AGG-01 Workout | EVT-02 Workout completed |
| VIEW-01 Training plan | CMD-03 Complete with Garmin activity |
| CMD-03 Complete with Garmin activity | EXT-01 Garmin Connect |
| EXT-01 Garmin Connect | AGG-03 Completed activity |
| AGG-03 Completed activity | EVT-04 Workout completed with Garmin activity |
| VIEW-03 Training plan | CMD-02 Undo workout completion |
| CMD-02 Undo workout completion | AGG-02 Workout |
| AGG-02 Workout | EVT-03 Workout completion undone |
| EVT-04 Workout completed with Garmin activity | VIEW-04 Completed activity |
| EVT-02 Workout completed | VIEW-05 Manual complete workout |
| VIEW-05 Manual complete workout | CMD-04 Set completed activity details |
| CMD-04 Set completed activity details | AGG-04 Completed activity |
| AGG-04 Completed activity | EVT-05 Workout completed manually |
| EVT-05 Workout completed manually | VIEW-06 Manually completed activity |
| VIEW-01 Training plan | CMD-05 Complete with activity file |
| CMD-05 Complete with activity file | AGG-05 Completed activity |
| AGG-05 Completed activity | EVT-06 Workout completed with activity file |
| EVT-06 Workout completed with activity file | VIEW-04 Completed activity |

## 5. Data

### AGG-01 Workout (CMD-01 → EVT-02)

| Field |
|---|
| Training plan |
| Week |
| Day |
| Completed |

### AGG-03 Completed activity (EXT-01 → EVT-04)

| Field |
|---|
| Garmin activity ID |
| Workout |
| Name |
| Activity type |
| Start |
| Workout name |
| Distance |
| Duration |
| Moving time |
| Average pace |
| Average HR |
| Max HR |
| Cadence |
| Training load |
| Aerobic effect |
| Anaerobic effect |
| Effort |
| Feel |
| Compliance |
| LT HR |
| LT pace |
| Intervals (many) |
| Intervals › Kind |
| Intervals › Count |
| Intervals › Distance |
| Intervals › Duration |
| Intervals › Average pace |
| Intervals › Average HR |
| Intervals › Max HR |

### AGG-02 Workout (CMD-02 → EVT-03)

| Field |
|---|
| Training plan |
| Week |
| Day |

### CMD-04 Set completed activity details (VIEW-05 → AGG-04)

| Field |
|---|
| Duration |
| Distance |
| Effort |
| Feel |

### AGG-04 Completed activity (CMD-04 → EVT-05)

| Field |
|---|
| Duration |
| Distance |
| Effort |
| Feel |

### CMD-05 Complete with activity file (VIEW-01 → AGG-05)

| Field |
|---|
| Activity file |
| Effort |
| Feel |

### AGG-05 Completed activity (CMD-05 → EVT-06)

| Field |
|---|
| Workout |
| Source |
| File type |
| Start |
| Device |
| Distance |
| Duration |
| Moving time |
| Average pace |
| Average HR |
| Max HR |
| Cadence |
| Elevation gain |
| Elevation loss |
| Aerobic effect |
| Anaerobic effect |
| Effort |
| Feel |
| Periods (many) |
| Periods › Kind |
| Periods › Planned step |
| Periods › Start offset |
| Periods › Duration |
| Periods › Distance |
| Periods › Average pace |
| Periods › Average HR |
| Periods › Max HR |
| Periods › Cadence |
| Periods › Stride length |
| Periods › Ground contact time |
| Periods › Ground contact balance |
| Periods › Vertical oscillation |
| Periods › Vertical ratio |
| Periods › Elevation gain |
| Periods › Elevation loss |
| Samples (many) |
| Samples › Time offset |
| Samples › HR |
| Samples › Pace |
| Samples › Cadence |
| Samples › Altitude |

## 6. User stories

### US-01: Mark workout completed (CMD-01 → EVT-02)

As an athlete I want to mark a workout as completed, so that I can see in the week which workouts I have run.

```gherkin
Scenario: The athlete marks today's workout as completed
  Given the training plan has a workout on Tuesday in week 2
  And today is Tuesday in week 2
  When the athlete performs CMD-01 "Mark workout completed" with Week 2 and Day 1
  Then EVT-02 "Workout completed" is recorded
  And the button shows "✓ Completed"

Scenario: Completion is stored per training plan
  Given the device has the training plans "5k-2026" and "mile-2026"
  When the athlete performs CMD-01 "Mark workout completed" in "5k-2026" with Week 1 and Day 1
  Then EVT-02 "Workout completed" is recorded for "5k-2026"
  And week 1, day 1 in "mile-2026" is not shown as completed
```

### US-02: Complete with Garmin activity (CMD-03 → EVT-04)

As an athlete I want to choose the Garmin activity I ran when I complete a workout, so that the completion holds what I actually ran.

```gherkin
Scenario: The athlete completes a workout with a Garmin activity
  Given the training plan has a workout on Tuesday in week 2
  And Garmin Connect has a run from Tuesday at 17:30 that has not been chosen
  When the athlete performs CMD-03 "Complete with Garmin activity" with Week 2, Day 1 and the run
  Then EVT-04 "Workout completed with Garmin activity" is recorded
  And the button shows "✓ Completed"

Scenario: The Garmin list only shows runs that have not been chosen
  Given Garmin Connect has a run yesterday, a treadmill run 3 days ago, a bike ride today and a run 8 days ago
  And a run from 2 days ago has already been chosen for another workout
  When the athlete completes a workout in VIEW-01 "Training plan"
  Then the list shows the run from yesterday and then the treadmill run

Scenario: A chosen Garmin activity cannot be chosen again
  Given the run with Garmin activity ID 123 has been chosen for week 2, day 1
  When the athlete performs CMD-03 "Complete with Garmin activity" with Week 2, Day 3 and the run 123
  Then no Event is recorded

Scenario: An uploaded run cannot be chosen again
  Given EVT-06 "Workout completed with activity file" has been recorded for week 2, day 1 with a run that started on Tuesday at 17:30
  When the athlete performs CMD-03 "Complete with Garmin activity" with Week 2, Day 3 and the Garmin activity that started on Tuesday at 17:30
  Then no Event is recorded
```

### US-03: Undo workout completion (CMD-02 → EVT-03)

As an athlete I want to undo a completion, so that a workout I marked by mistake is shown as not completed again.

```gherkin
Scenario: The athlete undoes a completion
  Given EVT-02 "Workout completed" has been recorded for week 2, day 1
  When the athlete performs CMD-02 "Undo workout completion" with Week 2 and Day 1
  Then EVT-03 "Workout completion undone" is recorded
  And the button shows "Mark as completed"

Scenario: Undo makes the Garmin activity available again
  Given EVT-04 "Workout completed with Garmin activity" has been recorded for week 2, day 1 with the run 123
  When the athlete performs CMD-02 "Undo workout completion" with Week 2 and Day 1
  Then EVT-03 "Workout completion undone" is recorded
  And the run 123 is shown in the Garmin list again
```

### US-04: Set completed activity details (CMD-04 → EVT-05)

```gherkin
Scenario: The athlete enters Effort and Feel
  Given EVT-02 "Workout completed" has been recorded for a Tempo workout without a Garmin activity
  When the athlete performs CMD-04 "Set completed activity details" with Duration 40 minutes, Distance 8.2 km, Effort 7 and Feel "Normal"
  Then EVT-05 "Workout completed manually" is recorded with Effort 7 and Feel "Normal"
```

### US-05: Complete with activity file (CMD-05 → EVT-06)

As an athlete I want to upload the activity file from my watch when I complete a workout, so that the completion holds every period I ran and the coach can assess each repetition.

```gherkin
Scenario: The athlete completes a workout with a FIT file
  Given the training plan has a threshold workout on Tuesday in week 2 with 5 repetitions
  And the athlete has a FIT file of a run on Tuesday at 17:30 with 1 km auto laps
  When the athlete performs CMD-05 "Complete with activity file" with Week 2, Day 1 and the file
  Then EVT-06 "Workout completed with activity file" is recorded with the source "Activity file"
  And the periods hold the warm-up, 5 work periods, 4 recovery periods and the cool-down, each matched to its planned step

Scenario: A TCX file has no running dynamics
  Given the athlete has a TCX file of an easy run with HR and cadence
  When the athlete performs CMD-05 "Complete with activity file" with the file
  Then EVT-06 "Workout completed with activity file" is recorded with cadence
  And stride length and ground contact time are empty

Scenario: A file that is not a run is rejected
  Given the athlete has a FIT file of a bike ride
  When the athlete performs CMD-05 "Complete with activity file" with the file
  Then CMD-05 is rejected because only a run can complete a workout
  And no Event is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- The completion button toggles between "Mark as completed" and "✓ Completed". When the workout is not completed, pressing it shows three choices in this order: "Manual" (CMD-01, then VIEW-05 for the details), "Upload Garmin file" (CMD-05) and "Choose from Garmin list" (CMD-03). When it is completed, pressing it performs CMD-02, and the screen is shown again. The button is only shown for today's and earlier workouts. (CMD-01, CMD-02, CMD-03, CMD-05)
- Completion is stored on the server for the logged-in athlete (Feature-001), so it is the same on all devices. It belongs to the workout's ID (Feature-003), so it survives a recalculation of the training plan. If storing fails, the athlete is told, and the button keeps its previous state. (AGG-01, AGG-02)
- In the filter Today, recovery runs are never shown as the next workout: on a rest day and before the start, the next workout that is not a recovery run is shown. If a rest day has only recovery runs after it, the training plan is shown as completed, even before its last day. The URL parameter ?date=YYYY-MM-DD replaces today's date, for testing and review. (VIEW-01)
- Every workout and every activity step shows both pace and HR. When pace is the step's target and is a number or a range, the pace range is shown after it: a single pace ±5″ (4:30 gives 4:25–4:35), a range −2″ at the start and +2″ at the end (4:40–4:45 gives 4:38–4:47). (VIEW-01)
- Each activity step shows its type (Warm-up, Run, Recovery, Rest or Cool-down), duration as time or distance, pace, HR and an optional note. A repeat is shown as a dashed block "Repeat n× – <note>" with its steps inside; a repeat never contains another repeat. The number of activity steps counts each step inside a repeat once, not once per repetition. (VIEW-01)
- The workout types are Speed, Threshold, Tempo, Long run, Easy, Test race, Race and Recovery. Each type has a colour; Test race and Race share one. "‹ Week n" goes back in the history, or to the week if there is no history. A route to a day without a workout shows the filter Today. (VIEW-01)
- Today, Week and Workout are filters on the training plan in VIEW-01. Switching filter is UI only and records no Event: the tab "Today" shows Today, the tab "Plan" shows Week, and tapping a day card shows Workout. (VIEW-01)
- "Plan" shows the week the athlete looked at last. The first time, it shows the current week, i.e. the week that contains today's date, limited to the training plan's first and last week. (VIEW-01)
- In the filter Week, another week is chosen with a button in the week strip or with ‹ and ›. ‹ is disabled in the first week and › in the last, and the week strip scrolls the chosen week to the middle. (VIEW-01)
- The week looked at last is remembered on the device per training plan; it is UI state, not an Event. In the route #/week/<n>, a week number outside the training plan is limited to the first or last week. An unknown route shows the filter Today. (VIEW-01)
- In the week strip the chosen week is filled, the current week has a dot and deload weeks are dashed. The buttons ‹, › and the week buttons have an aria-label, e.g. "Week 3". (VIEW-01)
- The week volume "~km" is the volume the training plan gives for the week. The running time adds up the total time of the week's workouts without recovery runs and without workouts that have no total time, e.g. a race with a target time. "Completed x/y" counts all the week's workouts, recovery runs included, and "✓ Done" and x/y show the stored completion (CMD-01, CMD-02, CMD-03). (VIEW-01, VIEW-03)
- The Garmin list shows the athlete's activities from Garmin Connect from the last 7 days that are runs: running and Garmin's sub-types of running, e.g. treadmill, track and trail. Yoga, cycling, swimming and other activities are not shown. The list is sorted by date and time, newest first. (VIEW-01, CMD-03)
- A Garmin activity that has already been chosen is not shown in the list and cannot be chosen; its Garmin activity ID marks it as chosen. A Garmin activity completes at most one workout. (CMD-03, AGG-03)
- Choosing a Garmin activity fetches it from Garmin Connect (EXT-01) and records it as a Completed activity for the workout, which is then completed. NextStep does not match Garmin activities to workouts by itself; the athlete chooses. (CMD-03, EXT-01, AGG-03)
- The athlete can still complete a workout without a Garmin activity (CMD-01), e.g. when the watch was not used. VIEW-05 then lets the athlete enter Duration and Distance, and CMD-04 records them as a Completed activity (EVT-05). (AGG-04, CMD-01, CMD-04)
- With Duration and Distance the athlete can enter Effort and Feel, as in Garmin. Both are optional. Effort is the rating of perceived exertion (RPE) from 1 to 10. Feel is Very weak, Weak, Normal, Strong or Very strong. A Completed activity from Garmin (AGG-03) always uses Garmin's Effort and Feel. (CMD-04, AGG-04)
- Undoing a completion also removes its Completed activity, so the Garmin activity or the activity file can be used again. (CMD-02, AGG-03, AGG-05)
- The UI is in English. The bottom menu has the tabs "Today", "Plan", "Profile", "Goals" and "Statistics" (Feature-011); Garmin Connect is connected from "Profile" (Feature-008). (VIEW-01, VIEW-03)
- The fields of AGG-03 are read from the Garmin activity's summary and its intervals in the Personal API. Effort and Feel are the athlete's own rating in Garmin, and Compliance is Garmin's rating of how well the workout was followed. Fields that Garmin does not provide are left empty. (EXT-01, AGG-03)
- If Garmin Connect is not connected, or Garmin rejects the key, the Garmin list shows "Connect Garmin again", and the athlete can still complete the workout by hand (CMD-01). (CMD-03, EXT-01)
- CMD-05 accepts a FIT file or a TCX file (Garmin's Training Center format) of at most 10 MB that holds one run: FIT with the sport running, TCX with Sport "Running". A file that cannot be read, is not a run, holds more than one activity or starts in the future is rejected with the reason, and nothing is recorded. (CMD-05, AGG-05)
- The file is read into AGG-05 and is not kept. GPS positions, names, notes and the device's serial number are never stored; Device is only the product name. Samples keep HR, pace, cadence and altitude every 10 seconds for the chart in VIEW-04. Running dynamics (stride length, ground contact time and balance, vertical oscillation and ratio) are only in a FIT file from a watch or sensor that measures them; a TCX file has cadence at most. A field the file does not have is left empty. (CMD-05, AGG-05)
- The periods of AGG-05 are matched to the planned activity steps in this order: by the workout steps in a FIT file when the watch ran the workout as a structured workout; else by the laps when they follow the steps (manual or interval laps), by order and duration; else they are found from pace and HR per second, as work and recovery periods matched to the steps. A run without repetitions (easy run, long run, recovery run) is split into thirds. Kind is the planned step's kind (Warm-up, Run, Recovery, Rest or Cool-down); a period that matches no step has no Planned step. (AGG-05)
- Effort and Feel are read from a FIT file when the athlete rated the run on the watch. The athlete can enter them in "Upload Garmin file" when the file has none, and an entered value takes precedence. Effort is the RPE from 1 to 10, Feel Very weak, Weak, Normal, Strong or Very strong. (CMD-05, AGG-05)
- An activity completes at most one workout, whatever its source: an activity with the same start time as one already chosen, from a file or from the Garmin list, is rejected, and the Garmin list does not show a run that has been uploaded as a file. NextStep does not match activities to workouts by itself; the athlete chooses. A run from another day than the workout's can be used. (CMD-03, CMD-05, AGG-03, AGG-05)
- The solution covers running only for now. Workouts have no strength training. (VIEW-01)
- Without consent to health data (Manage health data consent), CMD-03, CMD-04 and CMD-05 are rejected with "Give consent to health data under Athlete Settings", and VIEW-04 and VIEW-06 are hidden; CMD-01 and CMD-02 still work. (CMD-03, CMD-04, CMD-05)

## 8. Integrations

| ID | System | API View | Incoming Command | Outgoing Event |
|---|---|---|---|---|
| EXT-01 | Garmin Connect | – | CMD-03 | EVT-04 |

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
| VIEW-01 | Training plan | (starting point) | CMD-01, CMD-03, CMD-05 |
| VIEW-03 | Training plan | (starting point) | CMD-02 |
| VIEW-05 | Manual complete workout | EVT-02 | CMD-04 |
| VIEW-04 | Completed activity | EVT-04, EVT-06 | – |
| VIEW-06 | Manually completed activity | EVT-05 | – |

**VIEW-01:** VIEW-01 and VIEW-03 are the same screen: the athlete's training plan. Today, Week and Workout are filters on the training plan, not separate views.

Today: the start screen, route #/ and the tab "Today" in the bottom menu; the app always opens here. With a workout today, also a recovery run, it shows that workout with the kicker "Today – <day> <date> · Week n". On a rest day it shows the notice "<day date>: rest" and the next workout with the kicker "Next workout". Before the training plan starts it shows "<day date>: before start" with the start date and the first workout with the kicker "Next workout". When no workout other than recovery runs is left, it shows "Training plan completed" and the training plan's closing message.

Week: route #/week/<n> and the tab "Plan". Shows, in this order: a hero with the kicker "Block b: <block name>", the heading "Week n" (with " – deload" or " – race") and key figures (week volume "~km", running time excluding recovery runs, number of recovery runs and completed "x/y"); the week strip with one button per week; the week navigation "‹ <dates Monday–Sunday> ›" with the week's label or block name; seven day cards, Monday to Sunday; and the training plan's footnote. A day card shows the workout type's colour as the left edge, the title, the summary, the time and "✓ Done" when the workout is completed; today's card has a ring. A day without a workout is shown as "Rest" and cannot be tapped. Tapping a day card shows the workout.

Workout: route #/workout/<week>/<day>, and the workout shown in Today. Shows, in this order: a hero with a bar in the workout type's colour, "‹ Week n" (only when opened from the week), the kicker "<day> <date> · Week n", the title, chips (workout type, level, deload) and key figures (total time, or target time for a race, pace, HR and number of activity steps); the summary on one line; the purpose ("Purpose"); splits, if the workout has them; the activity structure ("Activity structure") with numbered steps and an optional structure note; the control rules ("Control"); and the completion button for today's and earlier workouts. Completing offers three choices in this order: "Manual" (CMD-01, then VIEW-05), "Upload Garmin file" (CMD-05) and "Choose from Garmin list" (CMD-03).

Garmin activities: the list the athlete chooses from when completing. It shows the athlete's runs from Garmin Connect from the last 7 days that have not been chosen, newest first. Each row shows date and time, name, type, distance, duration and average pace.

Upload Garmin file: the athlete chooses a FIT or TCX file from the device, exported from Garmin Connect or copied from the watch, and can enter Effort and Feel when the file has none.

**VIEW-03:** VIEW-01 after the completion, with or without a Garmin activity. The completion button shows "✓ Completed" in green, and in the filter Week the day card shows "✓ Done" and completed "x/y" counts the workout.

**VIEW-04:** What is shown depends on the source. From Garmin Connect (EVT-04): the fields of AGG-03 and its intervals per kind. From an activity file (EVT-06): the summary of AGG-05; a table of its periods, each against its planned activity step with pace and HR marked as on target or not; a chart of HR and pace over time; and running dynamics per period when the file has them. A field the source does not have is not shown. When the run's date is not the workout's date, the view says "Run on <date>".

```gherkin
Scenario: Today on a rest day
  Given today is a rest day in the training plan
  When the athlete opens VIEW-01 "Training plan" with the filter Today
  Then the notice "<day date>: rest" is shown
  And the next workout that is not a recovery run is shown with the kicker "Next workout"

Scenario: Today before the training plan starts
  Given today is before the training plan's first Monday
  When the athlete opens VIEW-01 "Training plan" with the filter Today
  Then the notice "<day date>: before start" is shown with the start date
  And the first workout that is not a recovery run is shown with the kicker "Next workout"

Scenario: Today after the last day of the training plan
  Given today is after the training plan's last day
  When the athlete opens VIEW-01 "Training plan" with the filter Today
  Then "Training plan completed" is shown with the training plan's closing message

Scenario: Today with only a recovery run
  Given today's only workout is a recovery run
  When the athlete opens VIEW-01 "Training plan" with the filter Today
  Then the recovery run is shown with the kicker "Today"

Scenario: Only recovery runs are left
  Given today is a rest day with only recovery runs after it in the training plan
  When the athlete opens VIEW-01 "Training plan" with the filter Today
  Then "Training plan completed" is shown

Scenario: An activity step with pace as target
  Given a workout has a step with pace "4:30", HR "159–168" and pace as target
  When the athlete opens the workout in VIEW-01 "Training plan"
  Then the step shows "Pace 4:30 (4:25–4:35)"
  And the step shows "HR 159–168"

Scenario: Plan shows the week the athlete looked at last
  Given the athlete looked at week 5 last on the device
  When the athlete opens VIEW-01 "Training plan" with "Plan"
  Then the filter Week shows week 5

Scenario: The first time, Plan shows the current week
  Given no week has been looked at on the device
  And today is in week 3 of the training plan
  When the athlete opens VIEW-01 "Training plan" with "Plan"
  Then the filter Week shows week 3

Scenario: The athlete moves to the next week
  Given VIEW-01 "Training plan" shows week 4 with the filter Week
  When the athlete chooses "›"
  Then week 5 is shown

Scenario: There is no week after the last week
  Given the training plan has 12 weeks
  When the athlete opens VIEW-01 "Training plan" with the filter Week for week 12
  Then the button "›" is disabled

Scenario: A race week
  Given week 12 has the 5 km goal race with the target time "~21:15" and no total time
  When the athlete opens VIEW-01 "Training plan" with the filter Week for week 12
  Then the heading "Week 12 – race" is shown
  And the running time does not include the 5 km goal race

Scenario: A deload week
  Given week 4 is a deload week
  When the athlete opens VIEW-01 "Training plan" with the filter Week for week 4
  Then the heading "Week 4 – deload" is shown with seven day cards
  And the days without a workout are shown as "Rest"
```

## 10. Validation and open questions

### Resolved in version 29

| # | Question | Resolution |
|---|---|---|
| 1 | **Running dynamics from the Garmin list:** Does the Garmin Connect Personal API give laps, samples and running dynamics for an activity, so a run chosen from the Garmin list (AGG-03) can have periods like an uploaded file (AGG-05)? | Version 29: EXT-01 is the known Garmin Personal API, the same API as Garmin Connect. The laps (splits) and, where the API allows it, the activity's original FIT file are read from it, so a run from the Garmin list gets periods and running dynamics like an uploaded file. It is verified against the API when the code is written; what the API does not give stays empty. |
| 2 | **Activity files:** Should the athlete be able to upload the activity file from the watch, and which formats and data are kept? | Version 28: yes, FIT and TCX. The choices are "Manual", "Upload Garmin file" and "Choose from Garmin list", in that order. The file and its GPS positions are not kept; AGG-05 keeps the summary, the periods matched to the planned steps, running dynamics and samples every 10 seconds. |
| 3 | **Sending workouts to Garmin:** "Garmin setup by hand" says the workout will be sent to Garmin, but the Garmin Connect Personal API can only read activities, workouts performed and heart rate zones. Should another Garmin API be used to send workouts, or are the steps still typed in by hand? | Not relevant |
| 4 | **Garmin terminology:** Garmin Connect calls the plan the athlete follows a training plan. Should the schedule use Garmin's term? | Yes (version 17). Schedule is renamed Training plan in all names and texts: the bounded context Training Plan, VIEW-01 and VIEW-03 "Training plan" and the field Training plan on Planned activity. |
| 5 | **Workout:** Garmin Connect calls what the athlete is to run on a given day a workout and the run it records an activity. Should Planned activity use Garmin's term? | Yes (version 18). Planned activity is renamed Workout in all names and texts, and activity is renamed workout where it means what the athlete is to run. Completed activity, Garmin activity, Garmin activity ID and Activity type keep their names, as Garmin calls the recorded run an activity. |
| 6 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 21: completion on the server and on the workout's ID (B1, B2); an English UI with the tabs "Today", "Plan", "Profile" and "Goals" (B4); the Garmin fields of AGG-03 (B15); no connection or a rejected key (B14); AGG-04 is the same concept as Completed activity, and CMD-04 is named "Set completed activity details" (B16). |
| 7 | **Strength training:** Workouts in the current program have strength A or B. Is strength training part of the solution? | No (version 22). The solution covers running only for now, so strength training has been removed. |

### Still open

None.
