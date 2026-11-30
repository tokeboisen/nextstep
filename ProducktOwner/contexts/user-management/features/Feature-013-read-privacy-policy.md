```yaml
id: Feature-013
use_case: Read privacy policy
bounded_context: User Management
product: Running Coach
source: models/Feature-013-read-privacy-policy.drawio
semantics: event-modeling-semantik.md
version: 4
status: draft
created: 2026-11-09
```

# Use case: Read privacy policy

## 1. Purpose

For the user and the athlete: read how Running Coach processes personal data – including heart rate and LT values, which are likely health data under GDPR – before creating a user and at any time after, so the athlete knows what is stored, why, with whom it is shared and which rights apply.

## 2. Actors

| Actor | UI Views |
|---|---|
| User | VIEW-01 |
| Athlete | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Privacy policy | 1 | 1 | User, Athlete |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The privacy policy of Running Coach: the data controller, the personal data and health data that are processed, the purposes and legal bases, recipients (Garmin Connect and, with the athlete's consent to AI feedback, OpenAI), storage and deletion, cookies, security and the user's rights. |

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

- The privacy policy is the page /privacy. It is open to everyone, also before the user has an account, and loads nothing from third parties. The UI is in English. (VIEW-01)
- Heart rate, LT HR, LT pace, max HR, the zones, race results with heart rate, Effort, Feel and the completed activities are treated as health data (GDPR article 9). The policy names explicit consent (article 9(2)(a)) as the legal basis for them and the contract (article 6(1)(b)) for the account. (VIEW-01)
- The policy says that with the athlete's consent to coach feedback with AI (Create user, Manage coach feedback settings), the planned workout, the completed activity, the assessment and the training context are sent to OpenAI (ChatGPT) as NextStep's data processor, in the USA, without name, email, birthdate (only an age group), GPS positions or free text, and that the consent can be withdrawn at any time. (VIEW-01)
- The policy says that an uploaded activity file (FIT or TCX) is read and not kept: GPS positions, names, notes and the device's serial number are discarded, and only the summary, the periods, running dynamics and samples of HR, pace, cadence and altitude are stored. (VIEW-01)
- The policy is changed when the processing changes, e.g. a new recipient or new data, and states the date of the latest change. (VIEW-01)
- The policy says that consent to health data is optional when the user is created, can be withdrawn and given again under Athlete Settings, and that without it NextStep processes no new health data and keeps the stored data hidden until consent is given again. (VIEW-01)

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
| VIEW-01 | Privacy policy | (starting point) | – |

**VIEW-01:** Opened with the link "Privacy policy" on the page "New user" (Create user) and at the bottom of the tab "Profile". It can be read without logging in. The page only shows information.

```gherkin
Scenario: The user reads the privacy policy before creating a user
  Given the user is on the page "New user" and is not logged in
  When the user opens VIEW-01 "Privacy policy" with the link "Privacy policy"
  Then the privacy policy is shown

Scenario: The athlete reads the privacy policy from Profile
  Given the athlete is logged in and on the tab "Profile"
  When the athlete opens VIEW-01 "Privacy policy" with the link at the bottom of the page
  Then the privacy policy is shown
```

## 10. Validation and open questions

### Resolved in version 4

| # | Question | Resolution |
|---|---|---|
| 1 | **Consent to health data:** The policy names explicit consent as the legal basis for health data. Create user now has the consent to AI feedback (version 3), but no consent to the processing of health data in NextStep itself. Should the athlete give that consent too (e.g. a checkbox) when creating a user? | Version 4: yes, optional when the user is created (Create user), and the athlete can withdraw it and give it again under Athlete Settings (Manage health data consent). Without it the health features are paused. The policy describes this. |

### Still open

1. **Erasure in an append-only event store:** The athlete has the right to erasure, but the event store is append-only. How are the athlete's data deleted (e.g. deleting the athlete's streams, or crypto-shredding with a key per athlete)?
2. **The data controller:** Who is the data controller, with name, address and email, as the policy must state?
