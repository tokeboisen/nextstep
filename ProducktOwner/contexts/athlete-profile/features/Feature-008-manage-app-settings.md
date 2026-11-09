```yaml
id: Feature-008
use_case: Manage app settings
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-008-manage-app-settings.drawio
semantics: event-modeling-semantik.md
version: 18
status: draft
created: 2026-10-31
```

# Use case: Manage app settings

## 1. Purpose

For the athlete: connect the Garmin Connect account, so completed activities can be imported, and choose whether coach feedback on completed workouts is written with AI.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Athlete Settings | 1 | 2 | Athlete |
| CMD-02 | Command | Set Garmin Connect API key | 2 | 2 | – |
| CMD-04 | Command | Set coach feedback | 2 | 4 | – |
| AGG-02 | Aggregate | Athlete Settings | 3 | 2 | – |
| AGG-04 | Aggregate | Athlete Settings | 3 | 4 | – |
| EVT-02 | Event | Garmin Connect API key updated | 4 | 2 | – |
| EVT-05 | Event | Coach feedback set | 4 | 4 | – |
| SVC-02 | Application Service | Garmin Connect Service | 5 | 2 | – |
| CMD-01 | Command | Get userprofile/settings | 6 | 2 | – |
| EXT-01 | External System | Garmin Connect | 7 | 2 | – |
| EVT-01 | Event | Garmin Connected | 8 | 2 | – |
| EVT-03 | Event | Garmin connection failed | 8 | 3 | – |
| SVC-03 | Application Service | Garmin Connect Service | 9 | 2 | – |
| CMD-03 | Command | Update Athlete settings | 10 | 2 | – |
| AGG-03 | Aggregate | Athlete Settings | 11 | 2 | – |
| EVT-04 | Event | Garmin Connect account connected | 12 | 2 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | Athlete settings for the solution |
| SVC-02 | Manages Garmin Connect communication Anti corruption layer |
| CMD-01 | Used to verify that the connection works |
| SVC-03 | Manages Garmin Connect communication Anti corruption layer |

## 4. Flows

| From | To |
|---|---|
| CMD-01 Get userprofile/settings | EXT-01 Garmin Connect |
| EXT-01 Garmin Connect | EVT-01 Garmin Connected |
| VIEW-01 Athlete Settings | CMD-02 Set Garmin Connect API key |
| CMD-02 Set Garmin Connect API key | AGG-02 Athlete Settings |
| AGG-02 Athlete Settings | EVT-02 Garmin Connect API key updated |
| EVT-02 Garmin Connect API key updated | SVC-02 Garmin Connect Service |
| SVC-02 Garmin Connect Service | CMD-01 Get userprofile/settings |
| EXT-01 Garmin Connect | EVT-03 Garmin connection failed |
| EVT-01 Garmin Connected | SVC-03 Garmin Connect Service |
| SVC-03 Garmin Connect Service | CMD-03 Update Athlete settings |
| CMD-03 Update Athlete settings | AGG-03 Athlete Settings |
| AGG-03 Athlete Settings | EVT-04 Garmin Connect account connected |
| VIEW-01 Athlete Settings | CMD-04 Set coach feedback |
| CMD-04 Set coach feedback | AGG-04 Athlete Settings |
| AGG-04 Athlete Settings | EVT-05 Coach feedback set |

## 5. Data

### AGG-02 Athlete Settings (CMD-02 → EVT-02)

| Field |
|---|
| Garmin Connect API Key |

### AGG-03 Athlete Settings (CMD-03 → EVT-04)

| Field |
|---|
| Garmin Connect |
| Garmin Connect › Key |
| Garmin Connect › Expiry |
| Garmin Connect › Connected |

### CMD-04 Set coach feedback (VIEW-01 → AGG-04)

| Field |
|---|
| AI feedback |
| AI API key |

### AGG-04 Athlete Settings (CMD-04 → EVT-05)

| Field |
|---|
| Coach feedback |
| Coach feedback › AI feedback |
| Coach feedback › AI API key |

## 6. User stories

### US-01: Set Garmin Connect API key (CMD-02 → EVT-02)

### US-02: Set coach feedback (CMD-04 → EVT-05)

As an athlete I want to choose whether my coach feedback is written with AI, so that I decide if it is worth the cost of an AI API key.

```gherkin
Scenario: The athlete chooses coach feedback with AI
  Given coach feedback is without AI
  When the athlete performs CMD-04 "Set coach feedback" with AI feedback on and an AI API key
  Then EVT-05 "Coach feedback set" is recorded
  And the key is stored encrypted and is not shown again

Scenario: AI feedback without a key is rejected
  Given no AI API key has been set
  When the athlete performs CMD-04 "Set coach feedback" with AI feedback on and no AI API key
  Then CMD-04 is rejected because AI feedback requires an AI API key
  And no event is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-02 Garmin Connect Service | EVT-02 | CMD-01 | EVT-01, EVT-03 |
| SVC-03 Garmin Connect Service | EVT-01 | CMD-03 | EVT-04 |

### Rules

- The key is only used after Garmin Connect has accepted it (EVT-01). If Garmin rejects it (EVT-03), the key is discarded, and VIEW-01 shows why. The key is stored encrypted and is never shown again. (CMD-02, SVC-02, EVT-03)
- The athlete enters the key's expiry date with the key, as Garmin does not return it. If Garmin later rejects the key, e.g. because it has expired or been deleted, completing with a Garmin activity shows "Connect Garmin again" (Feature-004). (CMD-02, AGG-03)
- Coach feedback is without AI until the athlete chooses AI. AI feedback requires an AI API key, which is stored encrypted and is never shown again; to change it, the athlete enters a new one. When the athlete chooses without AI, the key is kept, so AI can be chosen again without entering it. (CMD-04, AGG-04)
- The key is not checked when it is set. If the AI service later rejects it, the coach feedback is written from templates and says that the AI API key was rejected (Coach feedback on completed workout). (CMD-04)
- Athlete Settings is opened from the tab "Profile". The UI is in English. (VIEW-01)

## 8. Integrations

| ID | System | Incoming Command | Outgoing Event |
|---|---|---|---|
| EXT-01 | Garmin Connect | CMD-01 | EVT-01, EVT-03 |

## 9. Views

| ID | Name | Fed by | Triggers |
|---|---|---|---|
| VIEW-01 | Athlete Settings | (starting point) | CMD-02, CMD-04 |

**VIEW-01:** User enters the Garmin Connect API Key. User chooses coach feedback with or without AI and enters the AI API key when AI is chosen.

## 10. Validation and open questions

### Resolved in version 18

| # | Question | Resolution |
|---|---|---|
| 1 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 16: the key is checked with Garmin before it is used and is stored encrypted (B13); the expiry date is entered by the athlete (B14); opened from "Profile" with an English UI (B4). |
| 2 | **The name of the use case:** The use case also sets coach feedback, so "Manage Garmin Connect Account" no longer covers it. What is it called? | Version 18: "Manage app settings" – the athlete's technical settings for the app in Athlete Settings: the Garmin Connect account and coach feedback with or without AI. |

### Still open

None.
