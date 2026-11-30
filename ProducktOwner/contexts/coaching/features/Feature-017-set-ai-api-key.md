```yaml
id: Feature-017
use_case: Set AI API key
bounded_context: Coaching
product: Running Coach
source: models/Feature-017-set-ai-api-key.drawio
semantics: event-modeling-semantik.md
version: 1
status: draft
created: 2026-11-18
```

# Use case: Set AI API key

## 1. Purpose

For the admin: set NextStep's own OpenAI API key, which the AI coach (Coach feedback on completed workout) uses for every athlete who has consented to AI feedback, and replace it when it expires or is compromised – without a restart and without the key ever being shown again.

## 2. Actors

| Actor | UI Views |
|---|---|
| Admin | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | AI settings | 1 | 1 | Admin |
| CMD-01 | Command | Set AI API key | 2 | 1 | – |
| AGG-01 | Aggregate | AI settings | 3 | 1 | – |
| EVT-01 | Event | AI API key set | 4 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The admin's settings for the AI coach. |
| AGG-01 | NextStep's own settings for the AI coach. |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 AI settings | CMD-01 Set AI API key |
| CMD-01 Set AI API key | AGG-01 AI settings |
| AGG-01 AI settings | EVT-01 AI API key set |

## 5. Data

### CMD-01 Set AI API key (VIEW-01 → AGG-01)

| Field |
|---|
| AI API key |

### AGG-01 AI settings (CMD-01 → EVT-01)

| Field |
|---|
| AI API key |
| Set at |

## 6. User stories

### US-01: Set AI API key (CMD-01 → EVT-01)

As the admin I want to set NextStep's OpenAI API key, so that the AI coach can write feedback for the athletes who have consented to it.

```gherkin
Scenario: The admin sets the AI API key
  Given no AI API key has been set
  When the admin performs CMD-01 "Set AI API key" with a key
  Then EVT-01 "AI API key set" is recorded without the key
  And VIEW-01 "AI settings" shows that a key is set

Scenario: Only the admin can set the key
  Given an athlete who is not the admin is logged in
  When the athlete performs CMD-01 "Set AI API key"
  Then CMD-01 is rejected
  And no event is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- Only the admin can open VIEW-01 and perform CMD-01; for anyone else Coach answers 403. (VIEW-01, CMD-01)
- The key is stored encrypted in Coach and is never shown again, sent to the other systems or written in an event; EVT-01 "AI API key set" only says that a key was set and when. A new key replaces the old one. The key is visible ASCII characters without spaces, at most 1024 characters; otherwise CMD-01 is rejected with the reason. (CMD-01, AGG-01, EVT-01)
- The key set here is used by the AI coach. Until one is set, the key in the server's configuration (RUNNINGCOACH_OPENAI_API_KEY) is used, if there is one; without any key the coach feedback is written from templates (Coach feedback on completed workout). (AGG-01)
- The key is not checked when it is set. If OpenAI later rejects it, the coach feedback is written from templates and says "NextStep's AI key was rejected". (CMD-01)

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
| VIEW-01 | AI settings | (starting point) | CMD-01 |

**VIEW-01:** Opened by the admin from the tab "Profile" ("AI settings"). Shows whether a key is set, when it was set and the AI model, and has a field for a new key. The key is never shown again; the field is emptied after saving.

## 10. Validation and open questions

### Resolved in version 1

| # | Question | Resolution |
|---|---|---|
| – | – | – |

### Still open

None.
