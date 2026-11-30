```yaml
id: Feature-012
use_case: Coach feedback on completed workout
bounded_context: Coaching
product: Running Coach
source: models/Feature-012-coach-feedback-on-completed-workout.drawio
semantics: event-modeling-semantik.md
version: 9
status: draft
created: 2026-11-09
```

# Use case: Coach feedback on completed workout

## 1. Purpose

For the athlete: get feedback like an expert coach on each completed workout – whether it was run as planned, what went well, what to adjust and what it means for the next workouts – so the athlete learns to execute the training plan and sees early signs of fatigue. Rules measure the workout; an AI coach (ChatGPT) writes the feedback when the athlete has consented.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01, VIEW-02 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| EVT-01 | Event | Workout completed with Garmin activity | 1 | 1 | – |
| EVT-02 | Event | Workout completed manually | 1 | 2 | – |
| EVT-06 | Event | Workout completed with activity file | 1 | 3 | – |
| VIEW-01 | UI View | Coach feedback | 1 | 4 | Athlete |
| SVC-01 | Application Service | Coach | 2 | 1 | – |
| CMD-01 | Command | Assess workout | 3 | 1 | – |
| AGG-01 | Aggregate | Completed activity | 4 | 1 | – |
| EVT-03 | Event | Workout assessed | 5 | 1 | – |
| SVC-02 | Application Service | Feedback writer | 6 | 1 | – |
| CMD-02 | Command | Write feedback with AI | 7 | 1 | – |
| CMD-03 | Command | Write feedback from templates | 7 | 2 | – |
| EXT-01 | External System | ChatGPT | 8 | 1 | – |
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
| EVT-06 | Feature-004 Complete workout | EVT-06 Workout completed with activity file |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The coach feedback on a completed workout, shown on the workout below its Completed activity. |
| SVC-01 | Measures each completed workout against its plan, the athlete's zones and the training paradigm by fixed rules. |
| AGG-01 | A run the athlete has completed for a workout (Complete workout), with Coach's assessments and feedback on it. |
| SVC-02 | Writes the coach feedback from the assessment: with AI when the athlete has consented and is within the limits, otherwise from templates. |
| EXT-01 | OpenAI's API (ChatGPT), called with NextStep's own API key through Coach's anti-corruption layer for AI. As the coach it chooses what matters most in the assessment and writes the feedback as structured data. |
| AGG-02 | A run the athlete has completed for a workout (Complete workout), with Coach's assessments and feedback on it. |
| AGG-03 | A run the athlete has completed for a workout (Complete workout), with Coach's assessments and feedback on it. |
| VIEW-02 | The coach feedback on a completed workout, shown on the workout below its Completed activity. |

## 4. Flows

| From | To |
|---|---|
| EVT-01 Workout completed with Garmin activity | SVC-01 Coach |
| EVT-02 Workout completed manually | SVC-01 Coach |
| EVT-06 Workout completed with activity file | SVC-01 Coach |
| SVC-01 Coach | CMD-01 Assess workout |
| VIEW-01 Coach feedback | CMD-01 Assess workout |
| CMD-01 Assess workout | AGG-01 Completed activity |
| AGG-01 Completed activity | EVT-03 Workout assessed |
| EVT-03 Workout assessed | SVC-02 Feedback writer |
| SVC-02 Feedback writer | CMD-02 Write feedback with AI |
| SVC-02 Feedback writer | CMD-03 Write feedback from templates |
| CMD-02 Write feedback with AI | EXT-01 ChatGPT |
| EXT-01 ChatGPT | AGG-03 Completed activity |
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
| Assessment (many) |
| Assessment › Proposed verdict |
| Assessment › Measurements |
| Assessment › Findings |
| Assessment › Not assessed |
| Assessment › Data basis |
| Assessment › Feedback rules |

### AGG-02 Completed activity (CMD-03 → EVT-05)

| Field |
|---|
| Workout |
| Coach feedback (many) |
| Coach feedback › Verdict |
| Coach feedback › Headline |
| Coach feedback › Summary |
| Coach feedback › Went well |
| Coach feedback › Adjust |
| Coach feedback › Quality |
| Coach feedback › Running form |
| Coach feedback › Recovery |
| Coach feedback › Next workouts |
| Coach feedback › Not assessed |
| Coach feedback › Feedback model |
| Coach feedback › Written at |

### AGG-03 Completed activity (EXT-01 → EVT-04)

| Field |
|---|
| Workout |
| Coach feedback (many) |
| Coach feedback › Verdict |
| Coach feedback › Headline |
| Coach feedback › Summary |
| Coach feedback › Went well |
| Coach feedback › Adjust |
| Coach feedback › Quality |
| Coach feedback › Running form |
| Coach feedback › Recovery |
| Coach feedback › Next workouts |
| Coach feedback › Not assessed |
| Coach feedback › Evidence |
| Coach feedback › Feedback model |
| Coach feedback › AI model |
| Coach feedback › Prompt version |
| Coach feedback › ACL version |
| Coach feedback › Written at |

## 6. User stories

### US-01: Assess workout (CMD-01 → EVT-03)

As an athlete I want to get coach feedback on a completed workout, so that I know how well I executed it.

```gherkin
Scenario: A threshold workout run too hard
  Given the workout is the threshold pyramid at LT pace 4:30 and LT HR 165
  And EVT-06 "Workout completed with activity file" has been recorded where repetitions 3 and 4 were 4:22 and max HR reached 176
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the proposed verdict "Too hard"
  And the measurements say that repetitions 3 and 4 were 8 s/km faster than the target and max HR 11 bpm above LT HR

Scenario: An incomplete workout
  Given the workout has 5 repetitions
  And EVT-01 "Workout completed with Garmin activity" has been recorded with 3 active intervals
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the proposed verdict "Incomplete"

Scenario: Running form on an easy run
  Given EVT-06 "Workout completed with activity file" has been recorded for a long run with running dynamics
  And the cadence fell 6 steps per minute and the ground contact time rose 18 ms from the first to the last third at the same pace on flat ground
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the finding that the running form faded at the end
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Coach | EVT-01, EVT-02, EVT-06 | CMD-01 | EVT-03 |
| SVC-02 Feedback writer | EVT-03 | CMD-02, CMD-03 | EVT-05, EVT-04 |

### Rules

- SVC-01 assesses a workout automatically when it is completed with a Garmin activity (EVT-01), when the athlete has entered the details of a manual completion (EVT-02) or when it is completed with an activity file (EVT-06). The athlete can also ask for feedback on a completed workout in VIEW-01. Only completed workouts are assessed; after "Workout completion undone" (Complete workout) the feedback is not shown, and a new completion gets new feedback. (SVC-01, CMD-01)
- The assessment uses only the Completed activity from Complete workout. Data basis is "Activity file" (the summary, the periods matched to the planned steps, running dynamics and samples), "Garmin summary" (the activity's summary and its intervals summed per kind) or "Entered by the athlete" (Duration, Distance, Effort and Feel). What cannot be assessed from the data is listed in Not assessed, e.g. "HR" for a manual completion or "each repetition" for a Garmin summary, and the feedback says so. (CMD-01, AGG-01)
- CMD-01 measures and assesses the workout by TrainingParadigme/Feedback-rules.md: the measurements (pace and HR against the target per period, spread and fading of the repetitions, HR drift, HR recovery in the breaks, running form against the athlete's own baseline), the findings and a proposed verdict (As planned, Too hard, Too easy or Incomplete). Only the rules calculate; the rules there take precedence over any example in this model. (CMD-01, AGG-01)
- SVC-02 writes with AI (CMD-02) when the athlete has consented to coach feedback with AI (Manage coach feedback settings) and is within the limits, otherwise from templates (CMD-03). The limits are per athlete: at most 3 AI feedbacks per workout and 10 per day; above them the feedback is written from templates, and the feedback model says "Templates – AI limit reached". (SVC-02, CMD-02, CMD-03)
- With AI, EXT-01 is the coach: from the assessment and the context it chooses the two or three things that matter most today, writes them as an expert coach – concrete, encouraging and short – and sets the verdict. It may differ from the proposed verdict only with a reason that refers to the measurements or the context, e.g. hills, or a high Effort at a low HR. From templates the verdict is the proposed verdict. The structure of the feedback is the same either way (Feedback-rules.md, section 6). (CMD-02, EXT-01, AGG-03)
- Besides the planned workout, the Completed activity and the assessment, EXT-01 gets the context a coach needs: the athlete's LT HR, LT pace, max HR, zones and age group; the purpose of the block and the phase; the primary goal and the weeks to it; the workouts of the next 7 days; the key figures of the latest 3 to 4 workouts of the same type; the headlines of the latest two coach feedbacks; and the training load of the last 7 days against the last 28. (CMD-02, EXT-01)
- All data to and from EXT-01 passes Coach's anti-corruption layer for AI (Feedback-rules.md, section 7). Out: only the whitelisted fields, in fixed units and rounded; never the athlete's name, email, username or birthdate, never GPS positions or free text such as activity names and notes, and the IDs are replaced by local references (S1, P4). In: the answer must follow the feedback schema, refer only to steps and periods that exist, use only numbers from the input, never change or propose LT values or zones, and contain no medical diagnosis, links or markup. An answer that fails is not used: the feedback is written from templates, and the feedback model says why, e.g. "Templates – the AI answer was not valid". (CMD-02, EXT-01)
- EXT-01 is called with NextStep's own API key, which is kept outside the model and the code and is never shown. If EXT-01 does not answer, rejects the key or the limit of the OpenAI account is reached, the feedback is written from templates and says why. (CMD-02, EXT-01)
- Coach keeps all assessments and all coach feedback per workout; a new one never replaces an earlier one. Each Coach feedback has metadata: Feedback model ("Templates" or "AI", and the reason when AI was not used), AI model, Prompt version and ACL version (only with AI), the version of Feedback-rules.md, Data basis and Written at. VIEW-02 shows the latest written since the workout was last completed. (AGG-01, AGG-02, AGG-03)
- The feedback is shown on the workout in the tab "Plan" and "Today". The UI is in English. (VIEW-01, VIEW-02)
- Without consent to health data (Manage health data consent), SVC-01 does not assess the workout, and the athlete cannot ask for feedback; AI feedback also requires it. (SVC-01)

```gherkin
Scenario: Feedback on a threshold workout run as planned
  Given the workout is the threshold pyramid with 5 repetitions at LT pace 4:30 and LT HR 165
  And EVT-06 "Workout completed with activity file" has been recorded with 5 work periods at 4:28 to 4:33 and an average HR of 161 to 164
  When SVC-01 "Coach" reacts
  Then CMD-01 "Assess workout" is performed
  And EVT-03 "Workout assessed" is recorded with the proposed verdict "As planned" and each repetition on target

Scenario: Feedback with AI
  Given the athlete has consented to coach feedback with AI and has had 2 AI feedbacks today
  And EVT-03 "Workout assessed" has been recorded
  When SVC-02 "Feedback writer" reacts
  Then CMD-02 "Write feedback with AI" is performed
  And EVT-04 "Coach feedback written" is recorded with the feedback model "AI", the AI model, the prompt version and the ACL version

Scenario: Feedback from templates without consent
  Given the athlete has not consented to coach feedback with AI
  And EVT-03 "Workout assessed" has been recorded
  When SVC-02 "Feedback writer" reacts
  Then CMD-03 "Write feedback from templates" is performed
  And EVT-05 "Coach feedback written" is recorded with the feedback model "Templates"

Scenario: The AI limit is reached
  Given the athlete has consented to coach feedback with AI and has had 10 AI feedbacks today
  And EVT-03 "Workout assessed" has been recorded
  When SVC-02 "Feedback writer" reacts
  Then CMD-03 "Write feedback from templates" is performed
  And the feedback model is "Templates – AI limit reached"

Scenario: Feedback on a manual completion
  Given EVT-02 "Workout completed manually" has been recorded for an easy run with Duration 45 minutes, Distance 8.0 km and Effort 3
  When SVC-01 "Coach" reacts
  Then EVT-03 "Workout assessed" is recorded with the data basis "Entered by the athlete"
  And Not assessed includes "HR"
```

## 8. Integrations

| ID | System | API View | Incoming Command | Outgoing Event |
|---|---|---|---|---|
| EXT-01 | ChatGPT | – | CMD-02 | EVT-04 |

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
| VIEW-01 | Coach feedback | (starting point) | CMD-01 |
| VIEW-02 | Coach feedback | EVT-04, EVT-05 | – |

**VIEW-01:** Without feedback, e.g. after the athlete has changed the coach feedback settings or when the AI did not answer, the athlete can ask for feedback with the button "Get coach feedback".

**VIEW-02:** Shows the verdict and the headline, the summary, "Went well" and "Adjust"; for a speed, tempo or threshold workout the section "Quality session" with each repetition; "Running form" when the activity has running dynamics; "Recovery" and "Next workouts"; and at the bottom what was not assessed, the data basis and the feedback model: with AI (and the AI model) or from templates and why.

```gherkin
Scenario: The anti-corruption layer rejects an invented number
  Given the athlete has consented to coach feedback with AI
  When CMD-02 "Write feedback with AI" is performed and EXT-01 answers that repetition 3 was run at 4:15, which is not in the input
  Then the answer is not used, and the feedback is written from templates
  And the feedback model is "Templates – the AI answer was not valid"

Scenario: Personal data is never sent to the AI
  Given the athlete "Jane Runner" was born on 4 May 1980 and the activity file had GPS positions and the activity name "Morning run with Ann"
  When CMD-02 "Write feedback with AI" is performed
  Then EXT-01 gets the age group "45-49" and no name, email, birthdate, GPS positions or activity name

Scenario: The athlete asks for feedback
  Given a completed workout has no coach feedback
  When the athlete performs CMD-01 "Assess workout" from VIEW-01 "Coach feedback"
  Then EVT-03 "Workout assessed" is recorded
```

## 10. Validation and open questions

### Resolved in version 9

| # | Question | Resolution |
|---|---|---|
| 1 | **Who writes the feedback:** Is the feedback written by rules in the code or by AI? | Version 8: a hybrid. The rules always measure the workout and propose a verdict (CMD-01); the AI is the coach, which chooses what matters most, writes the feedback and sets the verdict with a reason when it differs. Without consent or AI, templates write from the proposed verdict. |
| 2 | **Data for the assessment:** Should the feedback assess each repetition from the activity file (FIT), or only the data the Garmin Personal API import already has? | Version 8: Complete workout imports the activity file (FIT or TCX, EVT-06) with periods matched to the planned steps, so CMD-01 assesses each repetition, HR drift, HR recovery and running form. The Garmin summary and the athlete's own entries are still used when there is no file. |
| 3 | **Where the feedback is stored:** Is the coach feedback an aggregate of its own or an entity on the Completed activity? | Version 3: an entity, Coach feedback (many), on the Completed activity, so all feedback is kept with metadata about the feedback model used, and it follows the completion when it is undone. Version 8: Coach keeps it per workout, as Coach is its own system. |
| 4 | **Which AI:** Which AI writes the coach feedback, and whose API key is used? | Version 8: ChatGPT (OpenAI) replaces Claude, called with NextStep's own API key. The athlete consents to AI feedback (Manage coach feedback settings) and has the limits of 3 AI feedbacks per workout and 10 per day. |

### Still open

1. **Agreement with OpenAI:** NextStep sends health data to OpenAI as its data processor. Who signs the data processing agreement with OpenAI, and should the account use zero data retention?
