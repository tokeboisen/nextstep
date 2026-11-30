```yaml
id: Feature-010
use_case: Reset password
bounded_context: User Management
product: Running Coach
source: models/Feature-010-reset-password.drawio
semantics: event-modeling-semantik.md
version: 3
status: draft
created: 2026-11-08
```

# Use case: Reset password

## 1. Purpose

For the admin: set a new password for a user who cannot log in, so the user can log in again without a new user being created.

## 2. Actors

| Actor | UI Views |
|---|---|
| Admin | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | Users | 1 | 1 | Admin |
| CMD-01 | Command | Reset password | 2 | 1 | – |
| AGG-01 | Aggregate | User | 3 | 1 | – |
| EVT-01 | Event | Password reset | 4 | 1 | – |
| EVT-02 | Event | Reset password failed | 4 | 2 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The admin sees the created users and sets a new password for one of them. |
| CMD-01 | A new password is set for a user. |
| AGG-01 | A person's user: the login and the personal data. An athlete is not a user but has one. |
| EVT-02 | - If the user does not exist - If the new password is invalid |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 Users | CMD-01 Reset password |
| CMD-01 Reset password | AGG-01 User |
| AGG-01 User | EVT-01 Password reset |
| AGG-01 User | EVT-02 Reset password failed |

## 5. Data

### CMD-01 Reset password (VIEW-01 → AGG-01)

| Field |
|---|
| Username |
| New password |

### AGG-01 User (CMD-01 → EVT-01, EVT-02)

| Field |
|---|
| Username |
| Password |

## 6. User stories

### US-01: Reset password (CMD-01 → EVT-01, EVT-02)

As an admin I want to set a new password for a user, so that the user can log in again.

```gherkin
Scenario: The admin resets a user's password
  Given the user "runner@example.com" exists
  When the Admin performs CMD-01 "Reset password" with Username "runner@example.com" and a new password of 12 characters
  Then EVT-01 "Password reset" is recorded
  And the user logs in with the new password and not with the old one

Scenario: Reset password fails when the new password is too short
  Given the user "runner@example.com" exists
  When the Admin performs CMD-01 "Reset password" with a new password of 11 characters
  Then EVT-02 "Reset password failed" is the answer with the reason that the password must be 12 to 128 characters
  And the password is not changed
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- Only the admin can open VIEW-01 and perform CMD-01. The admin is the predefined user with the static login (Feature-001). (VIEW-01, CMD-01)
- The user must be a created user (Feature-001 EVT-02 "User created"); the predefined user's password is set outside the model and cannot be reset here. The new password is 12 to 128 characters, as in Create user. Otherwise EVT-02 "Reset password failed" is the answer with the reasons, and nothing is changed. (CMD-01, EVT-02)
- EVT-01 "Password reset" stores the new password only as a hash, in the user's stream after EVT-02 "User created" in Feature-001. From then on only the new password works, and the user's remember-me cookies from before become invalid. (AGG-01, EVT-01)
- VIEW-01 "Users" is opened from the tab "Profile". The link is shown only to the admin; other users do not see it. (VIEW-01)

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
| VIEW-01 | Users | (starting point) | CMD-01 |

**VIEW-01:** Lists the created users with username and name. After EVT-01 "Password reset" the view says that the password has been reset; after EVT-02 "Reset password failed" it shows the reasons.

```gherkin
Scenario: A user who is not the admin cannot reset passwords
  Given the logged-in user is a created user
  When the user opens VIEW-01 "Users"
  Then access is denied

Scenario: Only the admin sees the link to Users
  Given the admin is logged in
  When the admin opens the tab "Profile"
  Then the link to VIEW-01 "Users" is shown
  And a user who is not the admin does not see the link
```

## 10. Validation and open questions

### Resolved in version 3

| # | Question | Resolution |
|---|---|---|
| 1 | **Who is the admin:** The project has the actor Admin, but no use case says who the admin is or how the admin logs in. | Version 1: the predefined user with the static login (Feature-001) is the admin. Created users are athletes only. VIEW-01 is the page /admin/users (B17). Version 2: VIEW-01 is opened from the tab "Profile", where only the admin sees the link. |
| 2 | **Storing a reset:** The event store is append-only, and the password hash is in Feature-001 EVT-02 "User created". How is a new password stored, and is EVT-02 "Reset password failed" stored? | EVT-01 "Password reset" is appended to the user's stream with the new hash; the latest EVT-01, or else EVT-02 in Feature-001, is the user's password. EVT-02 "Reset password failed" changes no state, so it is not stored: it is the answer CMD-01 gives VIEW-01. |

### Still open

None.
