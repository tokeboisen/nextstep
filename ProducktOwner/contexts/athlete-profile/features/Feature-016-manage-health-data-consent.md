```yaml
id: Feature-016
use_case: Manage health data consent
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-016-manage-health-data-consent.drawio
semantics: event-modeling-semantik.md
version: 1
status: draft
created: 2026-11-18
```

# Use case: Manage health data consent

## 1. Purpose

For the athlete: give, withdraw and give again the explicit consent to NextStep processing the athlete's health data (GDPR article 9), so the athlete decides whether heart rate, LT, zones and completed activities are used, and NextStep only processes them with a valid consent.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Health data consent | 1 | 1 | Athlete |
| CMD-01 | Command | Set health data consent | 2 | 1 | – |
| AGG-01 | Aggregate | Athlete | 3 | 1 | – |
| EVT-01 | Event | Health data consent set | 4 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The athlete's consent to NextStep processing health data. |
| AGG-01 | The athlete, who has a user. |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Health data consent | CMD-01 Set health data consent |
| CMD-01 Set health data consent | AGG-01 Athlete |
| AGG-01 Athlete | EVT-01 Health data consent set |

## 5. Data

### CMD-01 Set health data consent (VIEW-01 → AGG-01)

| Field |
|---|
| Health data consent |

### AGG-01 Athlete (CMD-01 → EVT-01)

| Field |
|---|
| Health data consent |
| Consent changed at |

## 6. User stories

### US-01: Set health data consent (CMD-01 → EVT-01)

As an athlete I want to give or withdraw my consent to health data, so that I decide whether NextStep uses my heart rate, LT and activities.

```gherkin
Scenario: The athlete withdraws the consent
  Given the athlete has consented to health data
  When the athlete performs CMD-01 "Set health data consent" with consent off
  Then EVT-01 "Health data consent set" is recorded with consent off and the time
  And Today shows "Health features are paused"

Scenario: The athlete gives the consent again
  Given the athlete withdrew the consent to health data
  When the athlete performs CMD-01 "Set health data consent" with consent on
  Then EVT-01 "Health data consent set" is recorded with consent on
  And the stored heart rate, LT and activities are shown again
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- Health data are heart rate, LT HR, LT pace, max HR, the zones, race results, Effort, Feel and the Completed activities (Read privacy policy). The first choice is made when the user is created (Create user, Create athlete); it is optional there. The athlete can withdraw it and give it again at any time; each change is recorded with its time, so the consent can be documented. (CMD-01, AGG-01)
- Without consent the health features are paused: NextStep processes no new health data. Completing a workout with Garmin, a file or details (Complete workout), setting LT HR and LT pace (Manage athlete running profile) and recording a race result (Approve LT after race) are rejected with "Give consent to health data under Athlete Settings"; marking a workout as completed still works. The zones, the LT estimate, the weekly distance from activities, the training plan and the coach feedback are not calculated, and the views hide the health data and say that it is paused. (AGG-01, EVT-01)
- Health data already stored is kept while paused and shown again when consent is given again; the training plan stays as it was, without HR targets, and changes made while paused are used the next time it is calculated. Erasure of health data is its own question (Read privacy policy). (AGG-01, EVT-01)
- An athlete created before this use case has no consent and starts paused; Today asks the athlete to give it. Consent to coach feedback with AI (Manage coach feedback settings) only has effect with consent to health data. (AGG-01)
- EVT-01 "Health data consent set" is published to Coach, which plans and gives feedback only with consent. (EVT-01)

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
| VIEW-01 | Health data consent | (starting point) | CMD-01 |

**VIEW-01:** Shown under Athlete Settings as "Health data", with the current choice, when it was made, what health data NextStep processes and why, a link to the privacy policy (Read privacy policy), and the button "Give consent" or "Withdraw consent". While there is no consent, Today shows the notice "Health features are paused" with a link to Athlete Settings.

```gherkin
Scenario: A completion with a file is rejected while paused
  Given the athlete has no consent to health data
  When the athlete uploads a FIT file to complete a workout
  Then the completion is rejected with "Give consent to health data under Athlete Settings"
  And no Event is recorded
```

## 10. Validation and open questions

### Resolved in version 1

| # | Question | Resolution |
|---|---|---|
| 1 | **Withdrawn consent:** What happens when the athlete withdraws the consent, and is it required to create a user? | Version 1: withdrawal pauses the health features, and the data already stored is kept and hidden until consent is given again. The consent is optional when the user is created. |

### Still open

None.
