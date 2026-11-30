```yaml
id: Feature-007
use_case: Approve LT after race
bounded_context: Athlete Profile
product: Running Coach
source: models/Feature-007-approve-lt-after-race.drawio
semantics: event-modeling-semantik.md
version: 11
status: draft
created: 2026-10-28
```

# Use case: Approve LT after race

## 1. Purpose

After a test race or the primary goal the athlete records the result, the system calculates a new LT with a standard algorithm, and the athlete approves it before it is set, so zones and paces follow the current form.

## 2. Actors

| Actor | UI Views |
|---|---|
| Athlete | VIEW-01, VIEW-02 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Race result | 1 | 1 | Athlete |
| CMD-01 | Command | Record race result | 2 | 1 | – |
| AGG-01 | Aggregate | Race | 3 | 1 | – |
| EVT-01 | Event | Race result recorded | 4 | 1 | – |
| SVC-01 | Application Service | LT estimator | 5 | 1 | – |
| CMD-02 | Command | Estimate LT | 6 | 1 | – |
| AGG-02 | Aggregate | Athlete | 7 | 1 | – |
| EVT-02 | Event | LT proposed | 8 | 1 | – |
| VIEW-02 | UI View | LT proposal | 9 | 1 | Athlete |
| CMD-03 | Command | Approve LT | 10 | 1 | – |
| CMD-04 | Command | Reject LT | 10 | 2 | – |
| AGG-03 | Aggregate | Athlete | 11 | 1 | – |
| EVT-04 | Event | LT rejected | 11 | 2 | – |
| EVT-03 | Event | LT approved | 12 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | Shows the test races and the primary goal that have been run and lets the athlete enter the result. |
| AGG-01 | A test race or the primary goal and its result. |
| AGG-02 | The athlete, who has a user. |
| VIEW-02 | Shows the current and the proposed LT HR and LT pace, the change, the race it comes from and how the zones will change. |
| AGG-03 | The athlete, who has a user. |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Race result | CMD-01 Record race result |
| CMD-01 Record race result | AGG-01 Race |
| AGG-01 Race | EVT-01 Race result recorded |
| EVT-01 Race result recorded | SVC-01 LT estimator |
| SVC-01 LT estimator | CMD-02 Estimate LT |
| CMD-02 Estimate LT | AGG-02 Athlete |
| AGG-02 Athlete | EVT-02 LT proposed |
| EVT-02 LT proposed | VIEW-02 LT proposal |
| VIEW-02 LT proposal | CMD-03 Approve LT |
| VIEW-02 LT proposal | CMD-04 Reject LT |
| CMD-03 Approve LT | AGG-03 Athlete |
| AGG-03 Athlete | EVT-03 LT approved |
| CMD-04 Reject LT | EVT-04 LT rejected |

## 5. Data

### AGG-01 Race (CMD-01 → EVT-01)

| Field |
|---|
| Distance |
| Date |
| Finishing time |
| Average HR |

### AGG-02 Athlete (CMD-02 → EVT-02)

| Field |
|---|
| Proposed LT HR |
| Proposed LT Pace |

### AGG-03 Athlete (CMD-03 → EVT-03)

| Field |
|---|
| LT HR |
| LT Pace |

## 6. User stories

### US-01: Record race result (CMD-01 → EVT-01)

As an athlete I want to record the result of a test race or my primary goal, so that my LT can be calculated from it.

```gherkin
Scenario: The athlete records a 5 km test
  Given a 5 km test race was planned on Saturday 23 January 2027
  When the athlete performs CMD-01 "Record race result" with 5 km in 21:15
  Then EVT-01 "Race result recorded" is recorded
```

### US-02: Approve LT (CMD-03 → EVT-03)

As an athlete I want to approve a new LT before it is set, so that my zones only change when I agree with the result.

```gherkin
Scenario: The athlete approves the new LT
  Given EVT-02 "LT proposed" has been recorded with LT pace 4:31
  When the athlete performs CMD-03 "Approve LT"
  Then LT Pace is 4:31
  And EVT-03 "LT approved" is recorded
```

### US-03: Reject LT (CMD-04 → EVT-04)

As an athlete I want to reject a proposed LT, for example after a race in heat or with a bad day, so that my zones stay as they are.

```gherkin
Scenario: The athlete rejects the new LT
  Given EVT-02 "LT proposed" has been recorded with LT pace 4:31 and the current LT pace is 4:29
  When the athlete performs CMD-04 "Reject LT"
  Then LT Pace is still 4:29
  And EVT-04 "LT rejected" is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 LT estimator | EVT-01 | CMD-02 | EVT-02 |

### Rules

- LT pace is calculated with Jack Daniels' VDOT. With v = distance / time in m/min and t = time in minutes: VO2 = −4.60 + 0.182258·v + 0.000104·v²; %VO2max = 0.8 + 0.1894393·e^(−0.012778·t) + 0.2989558·e^(−0.1932605·t); VDOT = VO2 / %VO2max. LT pace is the pace whose VO2 is 88 % of VDOT (solve the VO2 equation for v). (CMD-02)
- A race longer than a marathon (a distance in km above 42.195 km, the Ultra group in Training-Race.md) gives no LT proposal: VDOT is not valid beyond the marathon, and terrain and walking decide the time. (SVC-01)
- LT HR is only proposed from a 10 km race (LT HR = average HR) or a half marathon (LT HR = average HR / 0.96). One mile and 5 km are run above LT, so they do not change LT HR. Without an average HR the proposal has LT pace only. (CMD-02)
- LT is never set without the athlete's approval. The proposal is shown next to the threshold activities of the last weeks, so the athlete can compare before approving. (VIEW-02, CMD-03)
- EVT-03 "LT approved" makes the Athlete zones calculator calculate the zones (Manage athlete running profile), and the training plan is recalculated from the next Monday (Calculate training plan). (EVT-03)
- LT is always updated from races and test races, including the primary goal race: every recorded result gives an LT proposal (CMD-02). LT is not revised from threshold activities. The proposal is only set when the athlete approves it (CMD-03). (CMD-01, CMD-02, CMD-03)
- Proposed LT pace is rounded to whole seconds per km and proposed LT HR to whole beats. (CMD-02, AGG-02)
- Without consent to health data (Manage health data consent), CMD-01 "Record race result" is rejected with "Give consent to health data under Athlete Settings", and SVC-01 does not react. (CMD-01, SVC-01)

```gherkin
Scenario: LT pace is estimated from the result
  Given EVT-01 "Race result recorded" has been recorded with 5 km in 21:15
  When SVC-01 "LT estimator" reacts
  Then CMD-02 "Estimate LT" is performed
  And EVT-02 "LT proposed" is recorded with LT pace 4:31 and no LT HR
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
| VIEW-01 | Race result | (starting point) | CMD-01 |
| VIEW-02 | LT proposal | EVT-02 | CMD-03, CMD-04 |

**VIEW-01:** The athlete chooses the race and enters the finishing time and the average HR. The view is shown on the day after a test race or the primary goal until a result has been recorded.

**VIEW-02:** The athlete approves or rejects the proposal. Nothing changes before the athlete approves.

## 10. Validation and open questions

### Resolved in version 11

| # | Question | Resolution |
|---|---|---|
| 1 | **LT HR from a race:** The proposed LT HR uses rules of thumb (10 km average HR ≈ LT HR, half marathon average HR ≈ 96 % of LT HR). Should LT HR instead only be revised from threshold activities? | Version 4: no. LT is always updated from races and test races, and the athlete must approve it. Threshold activities are not used. |
| 2 | **Result from Garmin:** The result is entered by hand. When completion comes from Garmin (Feature-004), should the race result also come from Garmin? | Version 4: yes, in the long run. Result and average HR come from Garmin as an External System once there is a backend with a Garmin integration, like completion in Feature-004. Until then they are entered by hand. |
| 3 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 7: rounding of the proposed LT pace and LT HR (B12). |

### Still open

None.
