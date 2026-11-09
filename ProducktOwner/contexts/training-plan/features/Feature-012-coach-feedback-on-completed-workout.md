```yaml
id: Feature-012
use_case: Coach feedback on completed workout
bounded_context: Training Plan
product: Running Coach
source: models/Feature-012-coach-feedback-on-completed-workout.drawio
semantics: event-modeling-semantik.md
version: 4
status: draft
created: 2026-11-09
```

# Use case: Coach feedback on completed workout

## 1. Purpose

For the athlete: get feedback like an expert coach on each completed workout – whether it was run as planned, what went well, what to adjust and what it means for the next workouts – so the athlete learns to execute the training plan and sees early signs of fatigue.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01, VIEW-02 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| EVT-01 | Event | Workout completed with Garmin activity | 1 | 1 | – |
| EVT-02 | Event | Workout completed manually | 1 | 2 | – |
| VIEW-01 | UI View | Coach feedback | 1 | 3 | Athlete |
| SVC-01 | Application Service | Coach | 2 | 1 | – |
| CMD-01 | Command | Assess workout | 3 | 1 | – |
| AGG-01 | Aggregate | Completed activity | 4 | 1 | – |
| EVT-03 | Event | Workout assessed | 5 | 1 | – |
| SVC-02 | Application Service | Feedback writer | 6 | 1 | – |
| CMD-02 | Command | Write feedback with AI | 7 | 1 | – |
| CMD-03 | Command | Write feedback from templates | 7 | 2 | – |
| EXT-01 | External System | Claude | 8 | 1 | – |
| AGG-02 | Aggregate | Completed activity | 8 | 2 | – |
| AGG-03 | Aggregate | Completed activity | 9 | 1 | – |
| EVT-05 | Event | Coach feedback written | 9 | 2 | – |
| EVT-04 | Event | Coach feedback written | 10 | 1 | – |
| VIEW-02 | UI View | Coach feedback | 11 | 1 | Athlete |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| EVT-01 | Feature-004 Complete workout | EVT-04 Workout completed with Garmin activity |
| EVT-02 | Feature-004 Complete workout | EVT-05 Workout completed manually |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The coach feedback on a completed workout, shown on the workout below its Completed activity. |
| SVC-01 | Assesses each completed workout against its plan, the athlete's zones and the training paradigm. |
| AGG-01 | A run the athlete has completed for a workout, either chosen from Garmin or entered by hand. |
| SVC-02 | Writes the coach feedback from the assessment, with AI or from templates as the athlete has chosen. |
| EXT-01 | Anthropic's Claude API, called with the athlete's AI API key. It formulates the feedback from the assessment. |
| AGG-02 | A run the athlete has completed for a workout, either chosen from Garmin or entered by hand. |
| AGG-03 | A run the athlete has completed for a workout, either chosen from Garmin or entered by hand. |
| VIEW-02 | The coach feedback on a completed workout, shown on the workout below its Completed activity. |

## 4. Flows

| From | To |
|---|---|
| EVT-01 Workout completed with Garmin activity | SVC-01 Coach |
| EVT-02 Workout completed manually | SVC-01 Coach |
| SVC-01 Coach | CMD-01 Assess workout |
| VIEW-01 Coach feedback | CMD-01 Assess workout |
| CMD-01 Assess workout | AGG-01 Completed activity |
| AGG-01 Completed activity | EVT-03 Workout assessed |
| EVT-03 Workout assessed | SVC-02 Feedback writer |
| SVC-02 Feedback writer | CMD-02 Write feedback with AI |
| SVC-02 Feedback writer | CMD-03 Write feedback from templates |
| CMD-02 Write feedback with AI | EXT-01 Claude |
| EXT-01 Claude | AGG-03 Completed activity |
| AGG-03 Completed activity | EVT-04 Coach feedback written |
| CMD-03 Write feedback from templates | AGG-02 Completed activity |
| AGG-02 Completed activity | EVT-05 Coach feedback written |
| EVT-04 Coach feedback written | VIEW-02 Coach feedback |
| EVT-05 Coach feedback written | VIEW-02 Coach feedback |

## 5. Data

### CMD-01 Assess workout (SVC-01, VIEW-01 → AGG-01)

| Field |
|---|
| Workout |

### AGG-01 Completed activity (CMD-01 → EVT-03)

| Field |
|---|
| Workout |
| Coach feedback (many) |
| Coach feedback › Verdict |
| Coach feedback › Findings |
| Coach feedback › Not assessed |
| Coach feedback › Data basis |
| Coach feedback › Feedback rules |

### AGG-02 Completed activity (CMD-03 → EVT-05)

| Field |
|---|
| Workout |
| Coach feedback (many) |
| Coach feedback › Summary |
| Coach feedback › Went well |
| Coach feedback › Adjust |
| Coach feedback › Next workouts |
| Coach feedback › Feedback model |
| Coach feedback › Written at |

### AGG-03 Completed activity (EXT-01 → EVT-04)

| Field |
|---|
| Workout |
| Coach feedback (many) |
| Coach feedback › Summary |
| Coach feedback › Went well |
| Coach feedback › Adjust |
| Coach feedback › Next workouts |
| Coach feedback › Feedback model |
| Coach feedback › AI model |
| Coach feedback › Written at |

## 6. User stories

### US-01: Assess workout (CMD-01 → EVT-03)

As an athlete I want to get coach feedback on a completed workout, so that I know how well I executed it.

```gherkin
Scenario: A threshold workout run too hard
  Given the workout is the threshold pyramid at LT pace 4:30 and LT HR 165
  And EVT-01 "Workout completed with Garmin activity" has been recorded with average active pace 4:22 and max HR 176
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the verdict "Too hard"
  And the findings say that the pace was 8 s/km faster than the target and max HR 11 bpm above LT HR

Scenario: An incomplete workout
  Given the workout has 5 active intervals
  And EVT-01 "Workout completed with Garmin activity" has been recorded with 3 active intervals
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the verdict "Incomplete"
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Coach | EVT-01, EVT-02 | CMD-01 | EVT-03 |
| SVC-02 Feedback writer | EVT-03 | CMD-02, CMD-03 | EVT-05, EVT-04 |

### Rules

- SVC-01 assesses a workout automatically when it is completed with a Garmin activity (EVT-01) or when the athlete has entered the details of a manual completion (EVT-02). The athlete can also ask for feedback on a completed workout in VIEW-01. Only completed workouts are assessed; after "Workout completion undone" (Complete workout) the feedback is not shown, and a new completion gets new feedback. (SVC-01, CMD-01)
- The assessment uses only the data that Complete workout has imported or the athlete has entered. Data basis is "Garmin summary" (the Completed activity from the Garmin Personal API: the activity's summary and its intervals summed per kind) or "Entered by the athlete" (Duration, Distance, Effort and Feel). What cannot be assessed from the data is listed in Not assessed, e.g. "HR" for a manual completion or "each repetition" for intervals, and the feedback says so. (CMD-01, AGG-01)
- CMD-01 assesses the workout by TrainingParadigme/Feedback-rules.md: the verdict (As planned, Too hard, Too easy or Incomplete, F-10 – F-13), the criteria per workout type (F-20 – F-47) and for every workout (F-50 – F-56), with the parameters FP-01 – FP-24. The rules there take precedence over any example in this model. (CMD-01, AGG-01)
- SVC-02 writes with AI (CMD-02) when the athlete has chosen AI feedback in Athlete Settings, otherwise from templates (CMD-03). Both write from the same assessment, so the verdict and the findings are the same; only the wording differs. The feedback has a summary with the verdict, one or two things that went well, one or two things to adjust, what it means for the next workouts, and the data basis (Feedback-rules.md, F-60 – F-65). (SVC-02, CMD-02, CMD-03)
- CMD-02 sends EXT-01 the assessment, the planned workout and the athlete's zones, never the athlete's name, email or other personal data. If EXT-01 does not answer or rejects the AI API key, the feedback is written from templates, and the feedback model says why, e.g. "Templates – the AI API key was rejected". (CMD-02, EXT-01)
- All coach feedback is kept on the Completed activity as the entity Coach feedback (many), in the same stream as the completion (Complete workout); a new assessment or a new feedback never replaces an earlier one. Each Coach feedback has metadata: Feedback model ("Templates" or "AI", and the reason when AI was chosen but not used), AI model (the AI model's ID, only with AI), Feedback rules (the version of Feedback-rules.md), Data basis and Written at. VIEW-02 shows the latest. When the completion is undone, the Completed activity and its feedback are no longer shown. (AGG-01, AGG-02, AGG-03)
- The feedback is shown on the workout in the tab "Plan" and "Today". The UI is in English. (VIEW-01, VIEW-02)

```gherkin
Scenario: Feedback on a threshold workout run as planned
  Given the workout is the threshold pyramid with 5 active intervals at LT pace 4:30 and LT HR 165
  And EVT-01 "Workout completed with Garmin activity" has been recorded with 5 active intervals, average pace 4:31, average HR 162 and max HR 168
  When SVC-01 "Coach" reacts
  Then CMD-01 "Assess workout" is performed
  And EVT-03 "Workout assessed" is recorded with the verdict "As planned"

Scenario: Feedback from templates
  Given the athlete has chosen coach feedback without AI
  And EVT-03 "Workout assessed" has been recorded
  When SVC-02 "Feedback writer" reacts
  Then CMD-03 "Write feedback from templates" is performed
  And EVT-05 "Coach feedback written" is recorded with the feedback model "Templates"

Scenario: Feedback with AI
  Given the athlete has chosen coach feedback with AI and has an AI API key
  And EVT-03 "Workout assessed" has been recorded
  When SVC-02 "Feedback writer" reacts
  Then CMD-02 "Write feedback with AI" is performed
  And EVT-04 "Coach feedback written" is recorded with the feedback model "AI" and the AI model

Scenario: Feedback on a manual completion
  Given EVT-02 "Workout completed manually" has been recorded for an easy run with Duration 45 minutes, Distance 8.0 km and Effort 3
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the data basis "Entered by the athlete"
  And Not assessed includes "HR"
```

## 8. Integrations

| ID | System | Incoming Command | Outgoing Event |
|---|---|---|---|
| EXT-01 | Claude | CMD-02 | EVT-04 |

## 9. Views

| ID | Name | Fed by | Triggers |
|---|---|---|---|
| VIEW-01 | Coach feedback | (starting point) | CMD-01 |
| VIEW-02 | Coach feedback | EVT-04, EVT-05 | – |

**VIEW-01:** Without feedback, e.g. after the athlete has changed the coach feedback settings, the athlete can ask for feedback with the button "Get coach feedback".

**VIEW-02:** Shows the verdict as a heading, then "Went well", "Adjust" and "Next workouts", and at the bottom the data basis and the feedback model: with AI (and the AI model) or from templates.

```gherkin
Scenario: The AI API key is rejected
  Given the athlete has chosen coach feedback with AI
  When CMD-02 "Write feedback with AI" is performed and EXT-01 rejects the AI API key
  Then the feedback is written from templates
  And the feedback model is "Templates – the AI API key was rejected"

Scenario: The athlete asks for feedback
  Given a completed workout has no coach feedback
  When the athlete performs CMD-01 "Assess workout" from VIEW-01 "Coach feedback"
  Then EVT-03 "Workout assessed" is recorded
```

## 10. Validation and open questions

### Resolved in version 4

| # | Question | Resolution |
|---|---|---|
| 1 | **Who writes the feedback:** Is the feedback written by rules in the code or by AI? | Both, as the athlete chooses in Athlete Settings (Manage app settings). The rules always assess the workout (CMD-01); AI only formulates the feedback from the assessment, so the two never assess differently. |
| 2 | **Data for the assessment:** Should the feedback assess each repetition from the activity file (FIT), or only the data the Garmin Personal API import already has? | Version 1 only uses the Garmin summary from Complete workout and the athlete's own entries. Assessing each repetition, HR drift and HR recovery from the FIT file is a later version: Complete workout then imports the file, and CMD-01 gets more criteria, while the writing (SVC-02) is unchanged. |
| 3 | **Where the feedback is stored:** Is the coach feedback an aggregate of its own or an entity on the Completed activity? | Version 3: an entity, Coach feedback (many), on the Completed activity (Complete workout), so all feedback is stored on the activity with metadata about the feedback model used, and it follows the completion when it is undone. |

### Still open

None.
