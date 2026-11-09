```yaml
id: Feature-001
use_case: Create new athlete
bounded_context: User Management
product: Running Coach
source: models/Feature-001-create-new-athlete.drawio
semantics: event-modeling-semantik.md
version: 27
status: draft
created: 2026-10-26
```

# Use case: Create new athlete

## 1. Purpose

Creates a new athlete

## 2. Actors

| Actor | UI Views |
|---|---|
| User | VIEW-01 |

## 3. Elements

| ID | Type | Name | Column | Stack | Actors |
|---|---|---|---|---|---|
| VIEW-01 | UI View | New user | 1 | 1 | User |
| CMD-02 | Command | Create user | 2 | 1 | – |
| AGG-02 | Aggregate | User | 3 | 1 | – |
| EVT-02 | Event | User created | 4 | 1 | – |
| EVT-03 | Event | Create user failed | 4 | 2 | – |
| SVC-01 | Application Service | Create athlete | 5 | 1 | – |
| CMD-01 | Command | Create athlete | 6 | 1 | – |
| AGG-01 | Aggregate | Athlete | 7 | 1 | – |
| EVT-01 | Event | Athlete created | 8 | 1 | – |

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The user enters user information |
| CMD-02 | A user is created |
| AGG-02 | A user is created when a new athlete is created |
| EVT-03 | - If username is not unique - If password is invalid - If name, gender or birthdate is invalid |
| SVC-01 | Creates a new athlete. Relates the user aggregate to the new athlete aggregate. |
| AGG-01 | Athlete is the main user. |

## 4. Flows

| From | To |
|---|---|
| CMD-01 Create athlete | AGG-01 Athlete |
| AGG-01 Athlete | EVT-01 Athlete created |
| VIEW-01 New user | CMD-02 Create user |
| CMD-02 Create user | AGG-02 User |
| AGG-02 User | EVT-02 User created |
| EVT-02 User created | SVC-01 Create athlete |
| SVC-01 Create athlete | CMD-01 Create athlete |
| AGG-02 User | EVT-03 Create user failed |

## 5. Data

### AGG-01 Athlete (CMD-01 → EVT-01)

| Field |
|---|
| Username |
| Name |
| Gender |
| Birthdate |

### CMD-02 Create user (VIEW-01 → AGG-02)

| Field |
|---|
| Username |
| Password |
| Name |
| Gender |
| Birthdate |

### AGG-02 User (CMD-02 → EVT-02, EVT-03)

| Field |
|---|
| Username |
| Password |
| Name |
| Gender |
| Birthdate |

## 6. User stories

### US-01: Create user (CMD-02 → EVT-02, EVT-03)

As a user I want to create a user, so that an athlete is created for me and I can get a running profile and a training plan.

```gherkin
Scenario: Create user fails when the username is taken
  Given a user with the username "runner@example.com" exists
  When the user performs CMD-02 "Create user" with Username "Runner@example.com"
  Then EVT-03 "Create user failed" is the answer with the reason that the username is taken
  And no user is created

Scenario: Create user fails when the password is too short
  Given no user with the username "new@example.com" exists
  When the user performs CMD-02 "Create user" with a password of 11 characters
  Then EVT-03 "Create user failed" is the answer with the reason that the password must be 12 to 128 characters
  And no user is created

Scenario: A user is created
  Given no athlete exists
  When the user performs CMD-02 "Create user" with Username and Password
  Then EVT-02 "User created" is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| SVC-01 Create athlete | EVT-02 | CMD-01 | EVT-01 |

### Rules

- VIEW-01 "New user" has the link "Privacy policy", which opens the privacy policy (Read privacy policy) before the user creates the user. (VIEW-01)
- Age is not stored. It is always calculated from Birthdate, and it is used for the default LT HR in Feature-002 (CMD-01) and when dosing training. (AGG-01)
- SVC-01 creates the athlete as soon as the user has been created and relates the User to the new Athlete. (SVC-01)
- Anyone who can open the app can create a user with VIEW-01 "New user". The predefined user with the static login stays: the username toke@loenbro.dk and the athlete Toke Boisen, Male, born 23 March 1978; its password is kept outside the model. (VIEW-01, CMD-02, AGG-01)
- The athlete stays logged in with a cookie. A password is only ever stored as a hash: the predefined user's outside the model and the code, a created user's in EVT-02 "User created". (CMD-02, AGG-02)
- The username is an email address and is unique, regardless of upper and lower case; the predefined username is taken. The password is 12 to 128 characters. Name is required, gender is Male, Female or Other, and birthdate is a date before today. Otherwise EVT-03 "Create user failed" is the answer with the reasons, and nothing is created. (CMD-02, EVT-03)
- The predefined athlete starts with LT HR 169, LT pace 4:29/km, max HR 189 and a weekly distance of 25 km (Athlete.md and Athlete-zones.md). No training plan is imported; the Training plan engine (Feature-003) builds the first training plan. (AGG-01)

```gherkin
Scenario: The athlete is created for the new user
  Given EVT-02 "User created" has been recorded
  When SVC-01 "Create athlete" reacts
  Then CMD-01 "Create athlete" is performed
  And EVT-01 "Athlete created" is recorded
```

## 8. Integrations

| ID | System | Incoming Command | Outgoing Event |
|---|---|---|---|
| – | – | – | – |

## 9. Views

| ID | Name | Fed by | Triggers |
|---|---|---|---|
| VIEW-01 | New user | (starting point) | CMD-02 |

**VIEW-01:** Opened from the login page with "Create user". Shows why EVT-03 "Create user failed" happened and keeps what the user entered, except the password. After EVT-01 "Athlete created" the user is taken to the login page with the message that the user has been created.

## 10. Validation and open questions

### Resolved in version 27

| # | Question | Resolution |
|---|---|---|
| 1 | **Where are Name, Gender and Birthdate entered:** VIEW-01 lets the user enter user information, and CMD-02 creates a User with Username and Password. Athlete gets Name, Gender and Birthdate from CMD-01, which SVC-01 performs. Where does the user enter them? | Entered in VIEW-01 in the same form as Username and Password. CMD-02 creates the User, and SVC-01 passes Name, Gender and Birthdate on to CMD-01. |
| 2 | **More about the athlete:** Training also uses height, weight, resting HR, max HR, VO2max, PRs (half marathon, marathon, 10 km, 5 km, mile), years of training, injuries and the frame for training (equipment, track access, time per weekday). Which of them are fields on Athlete, and which belong to the running profile (Feature-002)? | Athlete holds the fixed personal data (as in Athlete.md): name, gender, birthdate, height, weight, PRs, years of training and injuries. The running profile (Feature-002) holds what changes the zones or the training plan: LT HR, LT pace, LT1, max and resting HR, VO2max, weekly distance, available days, time per weekday, equipment and track access. |
| 3 | **Spelling in descriptions:** The descriptions "Ahtlete is the main user." and "A user is created when a new athlete is cread" have spelling errors. Should they be "Athlete" and "created"? Athlete has the same description in Feature-002, so a change applies there too. | Corrected to "Athlete" and "created" in Feature-001 and Feature-002. |
| 4 | **Users in the current app:** The current app has one athlete, no users and no login; completion is stored on the device (Feature-004). When should users and login be introduced? | Users and login are introduced only when there is more than one athlete or data must be synchronised between devices. Until then the app has one athlete and no login, and Feature-001 is on hold. Changed in version 23: the app has a static login (Static login). |
| 5 | **Static login:** How does the user log in while Create user is disabled? | Version 23: with a static login for one predefined user, toke@loenbro.dk, whose athlete is Toke Boisen, Male, born 23 March 1978. Create user is disabled until users can be created. Login with Google can come later. |
| 6 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 24: login with a cookie and the password only as a hash outside the code (B3); the predefined athlete's start values (B5). Version 25: the imported training plan 5k-2026 has been removed; the Training plan engine (Feature-003) builds the first training plan. |
| 7 | **Creating users:** Version 26: Create user is enabled. How are users stored, what is a valid user, and what happens with EVT-03 "Create user failed"? | EVT-02 "User created" is stored in the user's own stream with the password as a BCrypt hash, and EVT-01 "Athlete created" in the athlete's stream; both are keyed by the username in lower case. The username is an email address; the password is 12 to 128 characters (B16). EVT-03 changes no state, so it is not stored: it is the answer CMD-02 gives VIEW-01. SVC-01 performs CMD-01 right after EVT-02 in the same request. A new athlete has no running profile; it is set in Feature-002. |

### Still open

None.
