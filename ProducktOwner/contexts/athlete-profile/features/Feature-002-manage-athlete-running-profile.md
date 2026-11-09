```yaml
id: Feature-002
use_case: Manage athlete running profile
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-002-manage-athlete-running-profile.drawio
semantics: event-modeling-semantik.md
version: 40
status: draft
created: 2026-10-27
```

# Use case: Manage athlete running profile

## 1. Purpose

Manages relevant athlete profile information that is needed to calculate training plans and calculate zones, LT

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Athlete running profile | 1 | 2 | Athlete |
| CMD-01 | Command | Set LT HR and LT Pace | 2 | 2 | – |
| CMD-02 | Command | Set current weekly distance | 2 | 3 | – |
| CMD-03 | Command | Set available days | 2 | 4 | – |
| AGG-01 | Aggregate | Athlete | 3 | 2 | – |
| AGG-02 | Aggregate | Athlete | 3 | 3 | – |
| AGG-03 | Aggregate | Athlete | 3 | 4 | – |
| EVT-07 | Event | LT approved | 4 | 1 | – |
| EVT-02 | Event | LT updated | 4 | 2 | – |
| EVT-03 | Event | Weekly distance set | 4 | 3 | – |
| EVT-04 | Event | Available days set | 4 | 4 | – |
| SVC-01 | Application Service | Athlete zones calculator | 5 | 2 | – |
| CMD-04 | Command | Calculate athlete zones | 6 | 2 | – |
| AGG-04 | Aggregate | Athlete | 7 | 2 | – |
| EVT-05 | Event | Athlete zones calculated | 8 | 2 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| EVT-07 | Feature-007 Approve LT after race | EVT-03 LT approved |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | Shows athlete running profile information and groups information. All groups have a short relevant description. The user cannot edit zones. They are always calculated when the user updates LT information. Each zone is described. |
| CMD-01 | The athlete updates LT HR and LT Pace. If the athlete does not know the LT HR and LT Pace then the system sets the LT HR calculated from age based on a standard age max HR calculation and pace 6:00. |
| CMD-03 | The user marks available days and adds training focus for each day. The user can add multiple sessions to a single day. A primary that must have a training focus and a secondary recovery run. Recovery Easy run Speed Threshold/tempo Long run |
| AGG-01 | Athlete is the main user. |
| AGG-02 | Athlete is the main user. |
| AGG-03 | Athlete is the main user. |
| AGG-04 | Athlete is the main user. |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Athlete running profile | CMD-01 Set LT HR and LT Pace |
| CMD-01 Set LT HR and LT Pace | AGG-01 Athlete |
| AGG-01 Athlete | EVT-02 LT updated |
| CMD-02 Set current weekly distance | AGG-02 Athlete |
| AGG-02 Athlete | EVT-03 Weekly distance set |
| CMD-03 Set available days | AGG-03 Athlete |
| AGG-03 Athlete | EVT-04 Available days set |
| EVT-02 LT updated | SVC-01 Athlete zones calculator |
| SVC-01 Athlete zones calculator | CMD-04 Calculate athlete zones |
| VIEW-01 Athlete running profile | CMD-02 Set current weekly distance |
| VIEW-01 Athlete running profile | CMD-03 Set available days |
| EVT-07 LT approved | SVC-01 Athlete zones calculator |
| CMD-04 Calculate athlete zones | AGG-04 Athlete |
| AGG-04 Athlete | EVT-05 Athlete zones calculated |

## 5. Data

### AGG-01 Athlete (CMD-01 → EVT-02)

| Field |
|---|
| LT HR |
| LT Pace |
| Max HR |

### AGG-02 Athlete (CMD-02 → EVT-03)

| Field |
|---|
| Weekly distance |

### AGG-03 Athlete (CMD-03 → EVT-04)

| Field |
|---|
| Available days |

### AGG-04 Athlete (CMD-04 → EVT-05)

| Field |
|---|
| Zones (many) |
| Zones › Zone |
| Zones › HR |
| Zones › Pace |

## 6. User stories

### US-01: Set LT HR and LT Pace (CMD-01 → EVT-02)

As an athlete I want to set my LT HR and LT pace, so that my zones and the pace and HR of my workouts follow my current form and not my target form.

```gherkin
Scenario: The athlete sets LT HR and LT pace
  Given the athlete has a running profile
  When the athlete performs CMD-01 "Set LT HR and LT Pace" with LT HR 169 and LT Pace 4:29
  Then EVT-02 "LT updated" is recorded
```

### US-02: Set current weekly distance (CMD-02 → EVT-03)

As an athlete I want to set my current weekly distance, so that the training plan starts at a volume I can handle.

### US-03: Set available days (CMD-03 → EVT-04)

As an athlete I want to mark the days I can train and the training focus of each day, so that the training plan fits my week.

```gherkin
Scenario: The athlete sets the available days
  Given the athlete has a running profile
  When the athlete performs CMD-03 "Set available days" with Tuesday Speed, Thursday Threshold/tempo, Saturday Long run and Wednesday and Sunday Easy run
  Then EVT-04 "Available days set" is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Athlete zones calculator | EVT-02, EVT-07 | CMD-04 | EVT-05 |

### Rules

- At the bottom of VIEW-01 "Athlete running profile" (the tab "Profile") is the link "Privacy policy", which opens the privacy policy (Read privacy policy). (VIEW-01)
- The HR zones are calculated as percentages of LT HR: Recovery under 77 %, Easy/long 77–86 %, Grey zone 86–88 %, LT1 ceiling 89–92 %, Grey zone (steady) 92–93 %, Sub-threshold 94–97 %, Threshold 96–100 % and Over LT2 above 100 %. The Grey zones are not target zones. LT1 HR is also a value of its own (see the open question "LT1 and max HR"). (SVC-01, CMD-04)
- The HR zones Z1–Z5 are set from the zones: Z1 Recovery, Z2 Easy/long, Z3 Grey zone and LT1 ceiling, Z4 Sub-threshold and Threshold, and Z5 Over LT2 up to max HR. (CMD-04)
- LT is only changed after a race (Approve LT after race): it is calculated with VDOT and set only when the athlete approves it; EVT-07 "LT approved" then makes SVC-01 calculate the zones. LT is never revised from threshold workouts. (CMD-01)
- The training focus of a day is Recovery, Easy run, Speed, Threshold/tempo or Long run (CMD-03). Workouts for a day are only chosen from session types of that focus: Speed days only Speed; Threshold/tempo days Threshold or Tempo; Long run days Long run; Easy run days Easy; Recovery run days Recovery. (CMD-03)
- HR is always a whole number greater than 0. Zone limits are rounded to the nearest whole beat, and the zones follow each other without gaps or overlaps. (CMD-04, AGG-04)
- Paces outside the threshold zones are set relative to LT pace: Recovery is LT pace + 1:45/km or slower, Easy/long LT pace + 1:00 to + 1:30/km, and Over LT2 LT pace − 0:15/km or faster. (CMD-04, AGG-04)
- Max HR is optional and gives the upper limit of HR zone Z5. Without it, the default max HR (208 − 0.7 × age) is used. (CMD-01, AGG-01)
- The secondary session is always a recovery run in the recovery zone (Training-Recovery.md), at most one per day. Sunday and the following Monday count as consecutive days. (CMD-03)
- The running profile is the tab "Profile" in the bottom menu. The UI is in English. (VIEW-01)

```gherkin
Scenario: The zones are calculated from LT HR
  Given EVT-02 "LT updated" has been recorded with LT HR 169
  When SVC-01 "Athlete zones calculator" reacts
  Then CMD-04 "Calculate athlete zones" is performed
  And EVT-05 "Athlete zones calculated" is recorded with Easy/long 130–145 and Threshold 162–169
```

## 8. Integrations

| ID | System | Incoming Command | Outgoing Event |
|---|---|---|---|
| – | – | – | – |

## 9. Views

| ID | Name | Fed by | Triggers |
|---|---|---|---|
| VIEW-01 | Athlete running profile | (starting point) | CMD-01, CMD-02, CMD-03 |

**VIEW-01:** The user updates information and saves all information. When the user saves the information then each command is triggered if there are changes.

Then user is shown a dialog which tells the user what is being updated. When updates are completed the user gets a message with short relevant information about the changes.

## 10. Validation and open questions

### Resolved in version 40

| # | Question | Resolution |
|---|---|---|
| 1 | **Default LT HR:** Which age-based formula gives the default max HR, and how is LT HR derived from it? | Max HR = 208 − 0.7 × age (Tanaka); LT HR = 89 % of max HR. Used only when no measured value exists, and shown as estimated. |
| 2 | **Pace zones:** Each zone has a pace (e.g. Threshold 4:30–4:40 at LT pace 4:29), but there is no rule for calculating the pace zones from LT pace. How are they calculated? | Pace zones are always calculated from LT pace with the offsets in the definition files: Threshold LT pace ±5″/km, Sub-threshold +5–10″/km, short pieces −10–15″/km (Training-Pyramid.md, Training-Tempo.md, Training-20x400.md). Athlete-zones.md follows them. |
| 3 | **LT1 and max HR:** The zones also use LT1 HR (the LT1 ceiling) and max HR, which are not fields on Athlete. Should the profile hold them, or are they calculated? | Max HR is a field on the profile (measured or estimated). LT1 HR is calculated as 89–92 % of LT HR and can be overwritten when measured. |
| 4 | **Recovery days:** No session type has the focus Recovery, and the current training plan has rest days ("Rest") and optional recovery runs in the recovery zone. What does a Recovery day contain? | A Recovery day contains rest or an optional recovery run in the recovery zone, defined in Training-Recovery.md (Type: Recovery). |
| 5 | **The secondary session:** Is the secondary easy run the optional recovery run of the current training plan ("Recovery (optional)"), which is left out of the week's running time and cut first when the athlete is tired? | The secondary session is always a recovery run in the recovery zone (Training-Recovery.md). Version 39: the former easy-zone "Secondary workout" in Training-EasyRun.md is removed, and the session is called a recovery run. |
| 6 | **Quality days in a row:** A week has at most two quality workouts, never on consecutive days. Should CMD-03 reject or warn about Speed and Threshold/tempo on consecutive days? | CMD-03 rejects Speed and Threshold/tempo on consecutive days and explains why. |
| 7 | **Showing the zones:** VIEW-01 describes the zones, but EVT-05 "Athlete zones calculated" does not feed a view. Should EVT-05 lead to VIEW-01 with the new zones? | Yes. EVT-05 "Athlete zones calculated" leads to VIEW-01 with the new zones. |
| 8 | **Spelling in names and descriptions:** The view is named "Ahtlete running profile", and the descriptions have "cannon", "descripion", "calcualated", "Ahtlete" and "All groups has". Should they be "Athlete running profile", "cannot", "description", "calculated", "Athlete" and "All groups have"? | Corrected to "Athlete running profile", "cannot", "description", "calculated", "Athlete" and "All groups have". |
| 9 | **Where the zones are stored:** Are the calculated zones stored on the workouts or on the athlete running profile? | Version 30: on the athlete running profile (AGG-04), together with weekly distance and available days. Workouts read them when the training plan is calculated (Feature-003). |
| 10 | **Views the athlete opens:** Does an Event lead to VIEW-01 "Athlete running profile"? | No (version 31). The athlete opens VIEW-01 "Athlete running profile" and is not taken there by an Event, so it has no incoming arrow. An Event only leads to a view when the athlete is taken there automatically. |
| 11 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 37: HR as whole numbers greater than 0 in zones without gaps or overlaps (B7); paces outside the threshold zones relative to LT pace (B8); the optional field Max HR (B9); LT only from races, never from threshold workouts (B10); the secondary session as a recovery run in the recovery zone (B11); the tab "Profile" and an English UI (B4). |

### Still open

None.
