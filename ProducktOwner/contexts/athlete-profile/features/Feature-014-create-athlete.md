```yaml
id: Feature-014
use_case: Create athlete
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-014-create-athlete.drawio
semantics: event-modeling-semantik.md
version: 3
status: draft
created: 2026-11-14
```

# Use case: Create athlete

## 1. Purpose

For a new user: an athlete is created automatically when the user is created, so the user can set a running profile and goals and get a training plan. An athlete is not a user but has one.

## 2. Actors

| Actor | UI Views |
|---|---|
| – | – |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| EVT-01 | Event | User created | 1 | 1 | – |
| SVC-01 | Application Service | Create athlete | 2 | 1 | – |
| CMD-01 | Command | Create athlete | 3 | 1 | – |
| AGG-01 | Aggregate | Athlete | 4 | 1 | – |
| EVT-02 | Event | Athlete created | 5 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| EVT-01 | Feature-001 Create user | EVT-02 User created |

### Descriptions

| ID | Description |
|---|---|
| SVC-01 | Creates a new athlete. Relates the user aggregate to the new athlete aggregate. |
| AGG-01 | The athlete, who has a user. |

## 4. Flows

| From | To |
|---|---|
| EVT-01 User created | SVC-01 Create athlete |
| SVC-01 Create athlete | CMD-01 Create athlete |
| CMD-01 Create athlete | AGG-01 Athlete |
| AGG-01 Athlete | EVT-02 Athlete created |

## 5. Data

### AGG-01 Athlete (CMD-01 → EVT-02)

| Field |
|---|
| Username |
| Name |
| Gender |
| Birthdate |
| Health data consent |

## 6. User stories

No user stories.

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Create athlete | EVT-01 | CMD-01 | EVT-02 |

### Rules

- SVC-01 creates the athlete as soon as EVT-01 "User created" arrives from Administration, with the user's Username, Name, Gender, Birthdate and Health data consent, the user's choice when the user was created (Manage health data consent). The athlete has the user: it is keyed by the username in lower case. A user gets at most one athlete; a repeated EVT-01 changes nothing. (SVC-01, AGG-01)
- Age is not stored. It is always calculated from Birthdate, and it is used for the default LT HR in Manage athlete running profile and when dosing training. (AGG-01)
- The predefined user toke@loenbro.dk has the athlete Toke Boisen, Male, born 23 March 1978, who starts with LT HR 169, LT pace 4:29/km, max HR 189 and a weekly distance of 25 km (Athlete.md and Athlete-zones.md); they are health data, so they are stored when the athlete has consented to health data (Manage health data consent). A new athlete has no running profile; it is set in Manage athlete running profile. (AGG-01)
- EVT-02 "Athlete created" is published to Coach, which plans for the athlete. (EVT-02)

```gherkin
Scenario: The athlete is created for the new user
  Given EVT-01 "User created" has arrived with Username "new@example.com", Name "New Runner", Gender "Other" and Birthdate 1988-08-08
  When SVC-01 "Create athlete" reacts
  Then CMD-01 "Create athlete" is performed
  And EVT-02 "Athlete created" is recorded for "new@example.com"

Scenario: A user gets only one athlete
  Given EVT-02 "Athlete created" has been recorded for "new@example.com"
  When EVT-01 "User created" for "new@example.com" arrives again
  Then no event is recorded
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

## 10. Validation and open questions

### Resolved in version 3

| # | Question | Resolution |
|---|---|---|
| 1 | **An athlete has a user:** An athlete was created in Create new athlete together with the user. Where does it belong now that Administration owns the users? | Version 1 (moved from Create new athlete, version 27): in Athlete Profile, in the Athlete app, created from the stimulus "User created". An athlete is not a user but has one. |

### Still open

None.
