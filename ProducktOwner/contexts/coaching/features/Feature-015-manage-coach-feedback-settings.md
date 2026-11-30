```yaml
id: Feature-015
use_case: Manage coach feedback settings
bounded_context: Coaching
product: Running Coach
source: models/Feature-015-manage-coach-feedback-settings.drawio
semantics: event-modeling-semantik.md
version: 3
status: draft
created: 2026-11-14
```

# Use case: Manage coach feedback settings

## 1. Purpose

For the athlete: consent to – or decline – coach feedback written with AI, when the user is created and at any time after, so the athlete decides whether the workout data, which includes health data, is sent to the AI service.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Coach feedback settings | 1 | 1 | Athlete |
| EVT-02 | Event | User created | 1 | 2 | – |
| SVC-01 | Application Service | Consent at sign-up | 2 | 2 | – |
| CMD-01 | Command | Set coach feedback | 3 | 1 | – |
| AGG-01 | Aggregate | Coach feedback settings | 4 | 1 | – |
| EVT-01 | Event | Coach feedback set | 5 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| EVT-02 | Feature-001 Create user | EVT-02 User created |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The athlete's settings for the coach feedback. |
| SVC-01 | Sets the athlete's first coach feedback setting from the choice made when the user was created. |
| AGG-01 | The athlete's consent to coach feedback written with AI. |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Coach feedback settings | CMD-01 Set coach feedback |
| EVT-02 User created | SVC-01 Consent at sign-up |
| SVC-01 Consent at sign-up | CMD-01 Set coach feedback |
| CMD-01 Set coach feedback | AGG-01 Coach feedback settings |
| AGG-01 Coach feedback settings | EVT-01 Coach feedback set |

## 5. Data

### CMD-01 Set coach feedback (VIEW-01, SVC-01 → AGG-01)

| Field |
|---|
| AI feedback |

### AGG-01 Coach feedback settings (CMD-01 → EVT-01)

| Field |
|---|
| Athlete |
| AI feedback |
| Consent changed at |

## 6. User stories

### US-01: Set coach feedback (CMD-01 → EVT-01)

As an athlete I want to choose whether my coach feedback is written with AI, so that I decide if my workout data is sent to the AI service.

```gherkin
Scenario: The athlete consents to coach feedback with AI
  Given coach feedback is without AI
  When the athlete performs CMD-01 "Set coach feedback" with AI feedback on
  Then EVT-01 "Coach feedback set" is recorded with AI feedback on and the time

Scenario: The athlete withdraws the consent
  Given the athlete has consented to coach feedback with AI
  When the athlete performs CMD-01 "Set coach feedback" with AI feedback off
  Then EVT-01 "Coach feedback set" is recorded with AI feedback off
  And the next coach feedback is written from templates
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Consent at sign-up | EVT-02 | CMD-01 | EVT-01 |

### Rules

- AI feedback is a consent: it is off until the athlete turns it on, and the athlete can withdraw it at any time. While it is off, the coach feedback is written from templates, and no workout data is sent to the AI service (Coach feedback on completed workout). (CMD-01, AGG-01)
- When a user is created with the choice "Get coach feedback with AI" (Create user), SVC-01 performs CMD-01 with AI feedback on; without it, nothing is recorded, and AI feedback stays off. (SVC-01, CMD-01)
- The AI is called with NextStep's own API key, which the athlete never sees or enters. The view says that the workout, the activity and the assessment are sent to OpenAI without the athlete's name, email or birthdate and without GPS positions, and links to the privacy policy (Read privacy policy). (CMD-01, VIEW-01)
- EVT-01 "Coach feedback set" holds the choice and when it was made, so the consent can be documented. The Coach feedback writer (Coach feedback on completed workout) reads the setting. (EVT-01)
- Consent to AI feedback only has effect together with consent to health data (Manage health data consent); without it, VIEW-01 says that AI feedback is paused. (CMD-01, AGG-01)

```gherkin
Scenario: The user consents when the user is created
  Given EVT-02 "User created" has been recorded with "Get coach feedback with AI"
  When SVC-01 "Consent at sign-up" reacts
  Then CMD-01 "Set coach feedback" is performed with AI feedback on
  And EVT-01 "Coach feedback set" is recorded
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
| VIEW-01 | Coach feedback settings | (starting point) | CMD-01 |

**VIEW-01:** Shown under Athlete Settings in the Athlete app ("Coach feedback"), which performs CMD-01 through Coach's API. The athlete chooses "Without AI – written from templates" or "With AI – written by ChatGPT", and the view explains what is sent to OpenAI and what never is.

## 10. Validation and open questions

### Resolved in version 3

| # | Question | Resolution |
|---|---|---|
| 1 | **Where the setting lives:** The AI API key is used by Coach. Which system stores the coach feedback settings? | Version 1 (moved from Manage app settings, version 18): Coach, so the key never leaves the system that uses it. The Athlete app shows the setting and calls Coach's API. |
| 2 | **The athlete's own AI API key:** Should the athlete still pay for AI feedback with an own AI API key? | Version 2: no. NextStep uses one API key of its own for ChatGPT, so AI API key is removed from CMD-01 and AGG-01, and AI feedback becomes the athlete's consent, which can also be given when the user is created. The keys the athletes have entered are deleted. |

### Still open

None.
