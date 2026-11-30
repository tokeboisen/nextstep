```yaml
id: Feature-001
use_case: Create user
bounded_context: User Management
product: Running Coach
source: models/Feature-001-create-user.drawio
semantics: event-modeling-semantik.md
version: 30
status: draft
created: 2026-10-26
```

# Use case: Create user

## 1. Purpose

For a person who wants to train with NextStep: create a user with an email and a password, so the person can log in, and an athlete is created for the user (Create athlete).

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

### Stimuli

| ID | Use case | Event in the use case |
|---|---|---|
| – | – | – |

### Descriptions

| ID | Description |
|---|---|
| VIEW-01 | The user enters user information |
| CMD-02 | A user is created |
| AGG-02 | A person's user: the login and the personal data. An athlete is not a user but has one. |
| EVT-03 | - If username is not unique - If password is invalid - If name, gender or birthdate is invalid |

## 4. Flows

| From | To |
|---|---|
| VIEW-01 New user | CMD-02 Create user |
| CMD-02 Create user | AGG-02 User |
| AGG-02 User | EVT-02 User created |
| AGG-02 User | EVT-03 Create user failed |

## 5. Data

### CMD-02 Create user (VIEW-01 → AGG-02)

| Field |
|---|
| Username |
| Password |
| Name |
| Gender |
| Birthdate |
| Health data consent |
| AI coach feedback |

### AGG-02 User (CMD-02 → EVT-02, EVT-03)

| Field |
|---|
| Username |
| Password |
| Name |
| Gender |
| Birthdate |
| Health data consent |
| AI coach feedback |

## 6. User stories

### US-01: Create user (CMD-02 → EVT-02, EVT-03)

As a user I want to create a user, so that I can log in and an athlete is created for me with a running profile and a training plan.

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
  Given no user with the username "new@example.com" exists
  When the user performs CMD-02 "Create user" with Username "new@example.com" and a password of 12 characters
  Then EVT-02 "User created" is recorded
```

## 7. Automation

| Application Service | Triggered by | Performs | Results in |
|---|---|---|---|
| – | – | – | – |

### Rules

- VIEW-01 "New user" has the choice "I consent to NextStep processing my health data", which is optional and not chosen until the user chooses it; it explains that heart rate, LT, zones and completed activities are health data, and that without consent the health features are paused (Manage health data consent). VIEW-01 also has the choice "Get coach feedback with AI", which can only be chosen together with the consent to health data and is not chosen until the user chooses it. It says that the workouts and activities, heart rate included, are then sent to OpenAI (ChatGPT) without name, email or birthdate, and that the choice can be changed later under Athlete Settings. AI coach feedback is the user's consent; without it the coach feedback is written from templates. (VIEW-01, CMD-02)
- VIEW-01 "New user" has the link "Privacy policy", which opens the privacy policy (Read privacy policy) before the user creates the user. (VIEW-01)
- Anyone who can open the app can create a user with VIEW-01 "New user". The predefined user with the static login stays: the username toke@loenbro.dk, the admin; its password is kept outside the model. (VIEW-01, CMD-02)
- EVT-02 "User created" is published to the other NextStep systems with Username, Name, Gender, Birthdate, Health data consent and AI coach feedback, never with the password or its hash. Athlete Profile creates the athlete from it (Create athlete), and Coaching sets the athlete's consent to AI feedback from it (Manage coach feedback settings). (EVT-02)
- The user stays logged in with a cookie that all NextStep apps accept. A password is only ever stored as a hash: the predefined user's outside the model and the code, a created user's in EVT-02 "User created". (CMD-02, AGG-02)
- The username is an email address and is unique, regardless of upper and lower case; the predefined username is taken. The password is 12 to 128 characters. Name is required, gender is Male, Female or Other, and birthdate is a date before today. Otherwise EVT-03 "Create user failed" is the answer with the reasons, and nothing is created. (CMD-02, EVT-03)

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
| VIEW-01 | New user | (starting point) | CMD-02 |

**VIEW-01:** Opened from the login page with "Create user". Shows why EVT-03 "Create user failed" happened and keeps what the user entered, except the password. After EVT-02 "User created" the user is taken to the login page with the message that the user has been created. The page is shown in the Athlete app and performs CMD-02 through Administration's API.

## 10. Validation and open questions

### Resolved in version 30

| # | Question | Resolution |
|---|---|---|
| 1 | **Where are Name, Gender and Birthdate entered:** VIEW-01 lets the user enter user information, and CMD-02 creates a User with Username and Password. Athlete gets Name, Gender and Birthdate from CMD-01, which SVC-01 performs. Where does the user enter them? | Entered in VIEW-01 in the same form as Username and Password. CMD-02 creates the User, and SVC-01 passes Name, Gender and Birthdate on to CMD-01. |
| 2 | **More about the athlete:** Training also uses height, weight, resting HR, max HR, VO2max, PRs (half marathon, marathon, 10 km, 5 km, mile), years of training, injuries and the frame for training (equipment, track access, time per weekday). Which of them are fields on Athlete, and which belong to the running profile (Feature-002)? | Athlete holds the fixed personal data (as in Athlete.md): name, gender, birthdate, height, weight, PRs, years of training and injuries. The running profile (Feature-002) holds what changes the zones or the training plan: LT HR, LT pace, LT1, max and resting HR, VO2max, weekly distance, available days, time per weekday, equipment and track access. |
| 3 | **Spelling in descriptions:** The descriptions "Ahtlete is the main user." and "A user is created when a new athlete is cread" have spelling errors. Should they be "Athlete" and "created"? Athlete has the same description in Feature-002, so a change applies there too. | Corrected to "Athlete" and "created" in Feature-001 and Feature-002. |
| 4 | **Users in the current app:** The current app has one athlete, no users and no login; completion is stored on the device (Feature-004). When should users and login be introduced? | Users and login are introduced only when there is more than one athlete or data must be synchronised between devices. Until then the app has one athlete and no login, and Feature-001 is on hold. Changed in version 23: the app has a static login (Static login). |
| 5 | **Static login:** How does the user log in while Create user is disabled? | Version 23: with a static login for one predefined user, toke@loenbro.dk, whose athlete is Toke Boisen, Male, born 23 March 1978. Create user is disabled until users can be created. Login with Google can come later. |
| 6 | **Decisions for the first app:** What does the first version of the app need that the model did not say? | Version 24: login with a cookie and the password only as a hash outside the code (B3); the predefined athlete's start values (B5). Version 25: the imported training plan 5k-2026 has been removed; the Training plan engine (Feature-003) builds the first training plan. |
| 7 | **Creating users:** Version 26: Create user is enabled. How are users stored, what is a valid user, and what happens with EVT-03 "Create user failed"? | EVT-02 "User created" is stored in the user's own stream with the password as a BCrypt hash, and EVT-01 "Athlete created" in the athlete's stream; both are keyed by the username in lower case. The username is an email address; the password is 12 to 128 characters (B16). EVT-03 changes no state, so it is not stored: it is the answer CMD-02 gives VIEW-01. SVC-01 performs CMD-01 right after EVT-02 in the same request. A new athlete has no running profile; it is set in Feature-002. |
| 8 | **User and athlete in different systems:** Administration owns the users and the Athlete app the athletes. Where is the athlete created? | Version 28: this use case only creates the user. An athlete is not a user but has one, so Create athlete (Athlete Profile) creates the athlete when EVT-02 "User created" arrives. The flow for the user is the same. |

### Still open

None.
