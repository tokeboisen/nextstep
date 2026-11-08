# Running Coach – app

Running Coach: Kotlin, Spring Boot 4.1, Java 21 og PostgreSQL 17, med en web-app (single-page app) på engelsk, som Spring Boot serverer. Al tilstand gemmes som events i én append-only tabel (`events`), og Flyway opretter tabellen ved opstart.

Koden skrives efter features i `../ProducktOwner/features/`. Dette slice dækker:

- **Feature-004 "Complete workout"**: VIEW-01/VIEW-03 "Training plan" med filtrene Today, Week og Workout; CMD-01 "Mark workout completed" → EVT-02 "Workout completed"; CMD-03 "Complete with Garmin activity" → EXT-01 "Garmin Connect" → AGG-03 Completed activity (felterne fra Garmin, B15) → EVT-04 "Workout completed with Garmin activity" med Garmin-listen (atletens løb fra de seneste 7 dage, der ikke er valgt) og VIEW-04 "Completed activity"; CMD-02 "Undo workout completion" → EVT-03 "Workout completion undone"; VIEW-05 "Manual complete workout" → CMD-04 "Set completed activity details" → AGG-04 Completed activity (Duration, Distance) → EVT-05 "Workout completed manually"; VIEW-06 viser den gemte Completed activity. Completion gemmes på serveren og hører til workoutens ID (B1, B2).
- **Feature-001 "Create new athlete"**: static login med én foruddefineret bruger, `toke@loenbro.dk`. Create user er slået fra. Atleten logger ind på en login-side og forbliver logget ind med en cookie (B3).
- **Feature-003 "Calculate training plan"** (version 31): AGG-03 Training plan og AGG-02 Workout. Findes der ingen training plan ved opstart, importeres det nuværende program 5k-2026 (`src/main/resources/seed/training-plan-5k-2026.json`) som EVT-02 "Training plan updated" for den foruddefinerede atlet. SVC-01 "Training plan engine" reagerer på stimuli fra Feature-002 og Feature-006 og udfører CMD-02 "Plan blocks and weeks" og CMD-01 "Calculate workouts" → EVT-02. Er det primære mål 5k-2026's eget løb (5 km lørdag 23. januar 2027), eller har atleten intet mål, genberegnes den importerede plan som før (resolved question 9). Ellers, og når atleten sætter sit første mål uden en plan, bygges planen fra bunden efter `../TrainingParadigme/Plan-regler.md` (resolved question 11): blokke og uger (`PlanWeeks`), dage, løb og restitution og fordeling af volumen (`BuildTrainingPlan`) og pas efter definitionsfilerne (`Sessions`). Hver plan kontrolleres mod paradigmet med tjekkene K-01 til K-27 (`ParadigmChecks`) og gemmes med en kvalitetsrapport, som fanen Plan viser under ugen. Parametrene står i `PlanRules`.
- **Feature-002 "Manage athlete running profile"**: VIEW-01 "Athlete running profile" (fanen "Profile") med CMD-01 "Set LT HR and LT Pace" → EVT-02 "LT updated", CMD-02 "Set current weekly distance" → EVT-03 "Weekly distance set" og CMD-03 "Set available days" → EVT-04 "Available days set". SVC-01 "Athlete zones calculator" reagerer på EVT-02 og udfører CMD-04 "Calculate athlete zones" → EVT-05 "Athlete zones calculated" med puls- og pacezoner og Garmin-zonerne. Har atleten ingen running profile ved opstart, gemmes startværdierne fra Feature-001: LT HR 169, LT pace 4:29/km, max HR 189 og 25 km om ugen.

- **Feature-006 "Manage goals"**: VIEW-01 "Goals" (fanen "Goals") med CMD-01 "Set primary goal" → EVT-02 "Primary goal set", CMD-02 "Plan test races" → EVT-03 "Test races planned" og CMD-03 "Remove primary goal" → EVT-04 "Primary goal removed". SVC-01 "Set default goal" reagerer på EVT-04 og udfører CMD-04 "Set primary goal" → EVT-05 "Primary goal set" med standardmålet "Run longer" på samme dato. VIEW-01 viser målet, testløbene i datoorden med ugerne imellem og til målet, planens længde i uger og target time ved siden af den forudsagte tid ud fra den aktuelle LT pace (VDOT-formlen fra Feature-007, B12).

- **Feature-007 "Approve LT after race"**: VIEW-01 "Race result" (`#/race-result`) med CMD-01 "Record race result" → AGG-01 Race → EVT-01 "Race result recorded". SVC-01 "LT estimator" reagerer på EVT-01 og udfører CMD-02 "Estimate LT" → AGG-02 Athlete → EVT-02 "LT proposed" med LT pace fra Jack Daniels' VDOT og LT HR fra 10 km (average HR) eller half marathon (average HR / 0,96), rundet til hele sekunder og hele slag. EVT-02 fører til VIEW-02 "LT proposal" (`#/lt-proposal`), hvor atleten udfører CMD-03 "Approve LT" → AGG-03 Athlete → EVT-03 "LT approved" eller CMD-04 "Reject LT" → EVT-04 "LT rejected". EVT-03 er stimulussen EVT-07 i Feature-002: Feature-002 SVC-01 beregner zonerne (EVT-05), og Feature-002 VIEW-01 og Feature-006's forudsagte tid følger den godkendte LT.

- **Feature-008 "Manage Garmin Connect Account"**: VIEW-01 "Athlete Settings" (`#/settings`, åbnes fra fanen "Profile") med CMD-02 "Set Garmin Connect API key" → AGG-02 Athlete Settings → EVT-02 "Garmin Connect API key updated". SVC-02 "Garmin Connect Service" reagerer på EVT-02 og udfører CMD-01 "Get userprofile/settings" i EXT-01 "Garmin Connect" → EVT-01 "Garmin Connected" eller EVT-03 "Garmin connection failed" (nøglen kasseres, og VIEW-01 viser hvorfor). SVC-03 "Garmin Connect Service" reagerer på EVT-01 og udfører CMD-03 "Update Athlete settings" → AGG-03 → EVT-04 "Garmin Connect account connected". Nøglen gemmes krypteret og vises aldrig igen.

Feature-006's EVT-02, EVT-03 og EVT-04 er stimuli til Feature-003 SVC-01 (EVT-09, EVT-10 og EVT-11), og Feature-007's EVT-03 "LT approved" fører via Feature-002 EVT-05 til EVT-08, så training planen genberegnes fra næste mandag efter en godkendt LT. SVC-01 læser stimuli i streamene `athlete-profile:<brugernavn>` og `goal:<brugernavn>`; Athlete Profile kender ikke Training Plan.

## Forudsætninger

- JDK 21
- Docker Desktop (til Postgres og til testene)

Gradle skal ikke installeres: wrapperen (`gradlew`, `gradlew.bat`) henter Gradle 9.8.2 og tjekker dens SHA-256.

```powershell
winget install --id Microsoft.OpenJDK.21 -e
```

```powershell
winget install --id Docker.DockerDesktop -e
```

## Start Postgres

Fra denne mappe:

```powershell
docker compose up -d
```

Databasen lytter kun på `127.0.0.1:5432`. Brugernavn, password og database hedder alle `runningcoach`; de er lokale dev-værdier. Stop med `docker compose down` (data bevares i volumen `postgres-data`; `docker compose down -v` sletter dem).

## Miljøvariabler

Appen starter ikke uden tre miljøvariabler. Ingen af dem – og heller ikke passwordet – må skrives i repoet.

| Variabel | Indhold |
|---|---|
| `RUNNINGCOACH_LOGIN_PASSWORD_HASH` | BCrypt-hash af passwordet til `toke@loenbro.dk` |
| `RUNNINGCOACH_REMEMBER_ME_KEY` | Hemmelig nøgle (mindst 32 tegn), som login-cookien signeres med |
| `RUNNINGCOACH_GARMIN_ENCRYPTION_KEY` | 32 tilfældige bytes i base64 (44 tegn), som atletens Garmin Connect API key krypteres med (Feature-008) |

1. Lav hashen. Kommandoen spørger efter passwordet, så det ikke havner i shell-historikken:

   ```powershell
   docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 ""
   ```

   Den skriver `:$2y$12$…`. Hashen er alt efter kolonet.

2. Lav nøglen (64 tilfældige tegn):

   ```powershell
   $b = New-Object byte[] 48; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

3. Lav krypteringsnøglen til Garmin (32 tilfældige bytes i base64):

   ```powershell
   $b = New-Object byte[] 32; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

   I Git Bash: `openssl rand -base64 32`.

4. Sæt variablerne i samme terminal, som appen startes fra. Brug enkelte anførselstegn, fordi hashen indeholder `$`:

   ```powershell
   $env:RUNNINGCOACH_LOGIN_PASSWORD_HASH = '<hashen>'
   $env:RUNNINGCOACH_REMEMBER_ME_KEY = '<nøglen>'
   $env:RUNNINGCOACH_GARMIN_ENCRYPTION_KEY = '<krypteringsnøglen>'
   ```

   I Git Bash: `export RUNNINGCOACH_LOGIN_PASSWORD_HASH='<hashen>'` osv.

Skiftes passwordet (ny hash) eller nøglen, bliver alle login-cookies ugyldige, og atleten skal logge ind igen. Skiftes krypteringsnøglen, kan den gemte Garmin Connect API key ikke længere læses: Garmin-listen viser "Connect Garmin again", og atleten skal taste en ny nøgle i Athlete settings.

`RUNNINGCOACH_GARMIN_BASE_URL` flytter Garmin Connect Personal API (standard `https://personal.connectapi.garmin.com`), f.eks. til en falsk Garmin på `http://127.0.0.1:<port>`, når appen afprøves.

Databasen kan flyttes med `RUNNINGCOACH_DB_URL`, `RUNNINGCOACH_DB_USERNAME` og `RUNNINGCOACH_DB_PASSWORD`; uden dem bruges Postgres fra `docker-compose.yml`.

## Kør appen

```powershell
.\gradlew.bat bootRun
```

I Git Bash: `./gradlew bootRun`. En anden port: `.\gradlew.bat bootRun --args='--server.port=8089'`.

Første gang importeres training planen 5k-2026 (loggen skriver "Training plan 5k-2026 importeret med 78 workouts"). Importen sker kun, når der ingen training plan er.

## Log ind

Åbn http://localhost:8080. Uden login sendes man til login-siden (`/login`). Log ind som `toke@loenbro.dk` med passwordet. Atleten forbliver logget ind i et år med cookien `remember-me` (HttpOnly), også efter genstart af browser og app.

Web-appen:

| Route | Visning |
|---|---|
| `#/` | Today (fanen "Today") |
| `#/week/<n>` | Week (fanen "Plan"); den senest viste uge huskes på enheden |
| `#/workout/<week>/<day>` | Workout med knappen "Mark as completed" / "✓ Completed". "Mark as completed" åbner en dialog med Garmin-listen (atletens løb fra Garmin Connect fra de seneste 7 dage, der ikke er valgt, nyeste først); en række udfører CMD-03, og "Complete without a Garmin activity" udfører CMD-01. Uden forbindelse, med en udløbet nøgle eller når Garmin afviser nøglen, viser listen "Connect Garmin again" med en knap til Athlete settings. Efter completion vises VIEW-04 (Garmin), VIEW-05 (tast Duration og Distance) eller VIEW-06 |
| `#/profile` | Athlete running profile (fanen "Profile"): LT, max HR, weekly distance, available days og zonerne. Save udfører kun kommandoerne for de ændrede data og viser i en dialog, hvad der gemmes. Knappen "Athlete settings: Garmin Connect" åbner `#/settings` |
| `#/settings` | Feature-008 VIEW-01 "Athlete Settings" (under fanen Profile): om Garmin Connect er forbundet, nøglens udløbsdato, og hvorfor Garmin afviste den seneste nøgle. Atleten taster Personal API key og udløbsdatoen; Save udfører CMD-02 og viser bagefter de gemte Events. Nøglen vises aldrig igen |
| `#/goals` | Goals (fanen "Goals"): primary goal (distance, dato, target time), testløb og planen. Datoer, der bryder reglerne, vises med begrundelsen, før atleten gemmer. Save udfører kun kommandoerne for de ændrede data, også "Remove primary goal", og siger til sidst, at training planen beregnes. Under formularen står afsnittet "Race results" med de løb, der er løbet, og knapperne til VIEW-01 og VIEW-02 (Feature-007) |
| `#/race-result` | Feature-007 VIEW-01 "Race result" (under fanen Goals): atleten vælger et testløb eller det primære mål, der er løbet og ikke har et resultat, og taster finishing time og average HR. Save udfører CMD-01, og atleten sendes til `#/lt-proposal`, når forslaget er beregnet. Registrerede resultater står nedenunder |
| `#/lt-proposal` | Feature-007 VIEW-02 "LT proposal": nuværende og foreslået LT HR og LT pace, ændringen, løbet, hvordan zonerne ændres, og de gennemførte threshold-workouts fra de seneste 4 uger. Knapperne "Approve LT" (CMD-03) og "Reject LT" (CMD-04) |

Today (`#/`) viser en besked med knappen "Record race result" fra dagen efter et testløb eller det primære mål, til resultatet er registreret, og en besked, når et LT-forslag venter (Feature-007).

`?date=YYYY-MM-DD` erstatter dagens dato, f.eks. http://localhost:8080/?date=2026-11-03#/.

## API

Alle endpoints kræver login (cookie). Uden login svarer `/api/…` `401`. `day` er ugedagen fra 0 (mandag) til 6 (søndag), og `week` tæller fra 1.

| Metode | Sti | Model |
|---|---|---|
| GET | `/api/training-plan?date=YYYY-MM-DD` | Den aktuelle training plan til VIEW-01/VIEW-03 (den, der senest fik EVT-02). Før den vises, reagerer Feature-003 SVC-01 på de stimuli, der er kommet, siden atletens training plan sidst blev beregnet, med `date` som dagens dato (B6) |
| GET | `/api/training-plans/{trainingPlan}?date=YYYY-MM-DD` | En bestemt training plan |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/mark-workout-completed` | CMD-01 → EVT-02 |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/complete-with-garmin-activity?date=YYYY-MM-DD` | CMD-03 → EXT-01 → AGG-03 → EVT-04; body `{"garminActivityId": 123}` |
| GET | `/api/garmin-activities?date=YYYY-MM-DD` | Garmin-listen til VIEW-01: `status` (`ACTIVITIES`, `CONNECT_GARMIN_AGAIN` eller `UNAVAILABLE`), `from`, `to` og `activities` (`garminActivityId`, `start` i lokal tid, `name`, `activityType`, `distance` i km, `duration` i sekunder og `averagePace` i sekunder pr. km) |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/undo-workout-completion` | CMD-02 → EVT-03 (fjerner også Completed activity, så en Garmin activity kan vælges igen) |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/set-completed-activity-details` | CMD-04 → EVT-05; body `{"duration": <sekunder>, "distance": <km>}` |
| GET | `/api/athlete-running-profile` | Feature-002 VIEW-01: LT, max HR, weekly distance, available days, zoner og Garmin-zoner |
| POST | `/api/athlete-running-profile/set-lt-hr-and-lt-pace` | Feature-002 CMD-01 → EVT-02 → SVC-01 → CMD-04 → EVT-05; body `{"ltHr": 169, "ltPace": <sekunder pr. km>, "maxHr": 189}` eller `{"ltUnknown": true}` |
| POST | `/api/athlete-running-profile/set-current-weekly-distance` | Feature-002 CMD-02 → EVT-03; body `{"weeklyDistance": <km>}` |
| POST | `/api/athlete-running-profile/set-available-days` | Feature-002 CMD-03 → EVT-04; body `{"days": [{"day": "TUESDAY", "focus": "SPEED", "secondarySession": false}, …]}` |
| GET | `/api/goals` | Feature-006 VIEW-01: `primaryGoal` (distance, `distanceInKm`, dato, uge, `targetTime` og `predictedTime` i sekunder), `planStart`, `planStartSaved`, `planWeeks`, `testRaces` (distance, dato, uge og `daysToNext`: dage til næste testløb eller til målet), `ltPace` og `predictedTimes` for One mile, 5 km, 10 km og Half marathon |
| POST | `/api/goals/set-primary-goal` | Feature-006 CMD-01 → EVT-02; body `{"distance": "FIVE_KM", "date": "2027-01-23", "targetTime": <sekunder>}` eller `{"distance": "DISTANCE_IN_KM", "distanceInKm": 7.5, "date": …}`. `targetTime` er valgfri |
| POST | `/api/goals/plan-test-races` | Feature-006 CMD-02 → EVT-03; body `{"testRaces": [{"distance": "ONE_MILE", "date": "2026-11-03"}, …]}` med alle testløb (en tom liste fjerner dem) |
| POST | `/api/goals/remove-primary-goal` | Feature-006 CMD-03 → EVT-04 → SVC-01 → CMD-04 → EVT-05 ("Run longer"); ingen body |
| GET | `/api/race-results?date=YYYY-MM-DD` | Feature-007 VIEW-01: `today`, `races` (testløbene og det primære mål med dato på eller før `date`, i datoorden: `kind` (`TEST_RACE`/`PRIMARY_GOAL`), distance, `distanceInKm`, dato, `providesLtHr`, `recorded`, `finishingTime` i sekunder og `averageHr`) og `ltProposalPending` |
| POST | `/api/race-results/record-race-result?date=YYYY-MM-DD` | Feature-007 CMD-01 → EVT-01 → SVC-01 → CMD-02 → EVT-02; body `{"distance": "FIVE_KM", "date": "2027-01-23", "finishingTime": 1275, "averageHr": 172}`. `averageHr` er valgfri |
| GET | `/api/lt-proposal?date=YYYY-MM-DD` | Feature-007 VIEW-02: `current` (LT HR, LT pace, max HR), `proposal` (null uden forslag; ellers `race` med resultatet, `proposedLtHr` (null = uændret), `proposedLtPace`, `ltHr`/`ltPace` efter godkendelsen, `ltHrChange`, `ltPaceChange`, `zones` nu og efter godkendelsen og `problem`, når zonerne ikke kan beregnes), `thresholdActivitiesFrom` og `thresholdActivities` (gennemførte threshold-workouts de seneste 4 uger til og med `date`) |
| POST | `/api/lt-proposal/approve-lt` | Feature-007 CMD-03 → EVT-03 → Feature-002 EVT-07 → Feature-002 SVC-01 → CMD-04 → EVT-05; ingen body |
| POST | `/api/lt-proposal/reject-lt` | Feature-007 CMD-04 → EVT-04; ingen body |
| GET | `/api/athlete-settings?date=YYYY-MM-DD` | Feature-008 VIEW-01: `garminConnect` med `connected`, `expiry`, `connectedAt`, `expired` (udløbsdatoen er passeret), `failure` og `failedAt` (Garmin afviste den seneste nøgle) og `checking`. Nøglen er aldrig med |
| POST | `/api/athlete-settings/set-garmin-connect-api-key?date=YYYY-MM-DD` | Feature-008 CMD-02 → EVT-02 → SVC-02 → CMD-01 → EXT-01 → EVT-01 → SVC-03 → CMD-03 → EVT-04, eller EVT-03; body `{"apiKey": "<nøglen>", "expiry": "2027-01-30"}` |

GET-svaret har uger med dage, workouts (med `id`, `completed`, `completedActivity` (AGG-04) og `garminActivity` (AGG-03)), ugens nøgletal (`runningTime` i minutter uden morning runs, `morningRuns`, `completed`/`workouts`, `previousWeek`/`nextWeek`) og `today`: hvad filteret Today viser på datoen (`WORKOUT`, `REST`, `BEFORE_START` eller `COMPLETED`), og `currentWeek`. Garmin-trin med pace som mål har `garminPace` (Garmin-intervallet). Uden `date` bruges serverens dato.

Feature-002's kommandoer svarer `204 No Content` eller `400` med begrundelsen på engelsk i `detail`, f.eks. når Speed og Threshold/tempo ligger på dage i træk.

Feature-006's kommandoer svarer også `204 No Content` eller `400` med begrundelsen i `detail`, f.eks. "The plan is shorter than 4 weeks: …" eller "The test race 10 km on Sunday 3 January 2027 is only 20 days before the primary goal …". Distancerne er `ONE_MILE`, `FIVE_KM`, `TEN_KM`, `HALF_MARATHON` og `DISTANCE_IN_KM` (kun det primære mål); `RUN_LONGER` sættes kun af SVC-01. Skriver to kommandoer til samme Goal samtidig, svarer den ene `409 Conflict`.

Feature-007's kommandoer svarer også `204 No Content` eller `400` med begrundelsen i `detail`, f.eks. "The test race 5 km on Saturday 23 January 2027 has not been run yet.", "A result has already been recorded for …" eller "There is no LT proposal to approve.". `date` på Feature-007's endpoints er dagens dato hos atleten som i training planen (web-appen sender den, også med `?date=`); uden `date` bruges serverens dato.

Feature-004's kommandoer svarer `204 No Content`. CMD-01 til en workout, der allerede er completed, og CMD-02 til en workout, der ikke er, gemmer intet. CMD-04 svarer `409 Conflict`, hvis workouten ikke er completed eller allerede har en Completed activity (også fra Garmin), og `400`, hvis Duration eller Distance mangler eller ikke er større end 0. CMD-03 svarer `409` med begrundelsen i `detail`, når workouten allerede er completed, eller når Garmin-aktiviteten allerede er valgt; `409` med `code` = `CONNECT_GARMIN_AGAIN`, når Garmin Connect ikke er forbundet, nøglen er udløbet, eller Garmin afviser den; `400`, når aktiviteten ikke er et løb fra de seneste 7 dage, eller Garmin ikke kender den; og `503`, når Garmin Connect ikke kan nås.

Feature-008's CMD-02 svarer `204`, når EVT-02 er gemt, og Garmin har svaret; GET `/api/athlete-settings` viser så, om nøglen blev forbundet. Mangler nøglen eller udløbsdatoen, er nøglen ikke synlige tegn uden mellemrum, eller er udløbsdatoen passeret, svarer den `400` med begrundelsen i `detail`, og intet gemmes. En ukendt training plan eller workout giver `404`. Skriver to kommandoer til samme workout samtidig, svarer den ene `409 Conflict`.

POST kræver CSRF-tokenet: web-appen læser cookien `XSRF-TOKEN` og sender den i headeren `X-XSRF-TOKEN`. Login-formularen sender i stedet det skjulte felt `_csrf`. Med curl skal man derfor først hente login-siden (den sætter cookien `XSRF-TOKEN`) og så sende samme værdi i headeren:

```powershell
curl.exe -s -c jar.txt -b jar.txt -o NUL http://localhost:8080/login
# Værdien af XSRF-TOKEN står i jar.txt
curl.exe -c jar.txt -b jar.txt -H "X-XSRF-TOKEN: <værdien>" -d "username=toke@loenbro.dk" --data-urlencode "password=<password>" http://localhost:8080/login
```

Det er nemmest at bruge web-appen.

## Kør testene

Docker Desktop skal køre. Testcontainers starter selv `postgres:17`, og testene laver et tilfældigt password, en tilfældig nøgle og en tilfældig krypteringsnøgle til Garmin, mens de kører. Garmin Connect er en falsk Garmin i testen (`FakeGarminConnect`, JDK's HttpServer på 127.0.0.1); testene kalder aldrig den rigtige Garmin.

```powershell
.\gradlew.bat test
```

Ligger projektet i OneDrive, kan OneDrive låse filer i `build/`, så Gradle fejler med "Unable to delete directory". Flyt build-mappen uden for OneDrive med miljøvariablen `RUNNINGCOACH_BUILD_DIR`:

```powershell
$env:RUNNINGCOACH_BUILD_DIR = "$env:USERPROFILE\tools\build\running-coach"
```

Testene hedder efter Gherkin-scenarierne og nævner element-ID'erne, f.eks. `The athlete undoes a completion - CMD-02 records EVT-03 after EVT-02` og `A race week - Week 12 is a race week, and the running time does not include the 5 km test`. Garmin-scenarierne (US-02 og "Undo makes the Garmin activity available again") bruger hver sin nøgle og Garmin-konto hos den falske Garmin og hver sit Garmin activity ID (scenariernes "run 123"). Feature-008 har ingen Gherkin-scenarier; testene følger reglerne i sektion 7. Scenariet "Plan shows the week the athlete looked at last" er UI-tilstand på enheden og har ingen servertest. Feature-006's scenarier har faste datoer (f.eks. CMD-01 onsdag 28. oktober 2026 giver Plan start mandag 2. november 2026); de bruger egne atleter og får dagens dato som parameter, mens API-testene bruger datoer ud fra den foruddefinerede atlets Plan start. Feature-007's scenarier gør det samme (f.eks. `The athlete records a 5 km test - CMD-01 with 5 km in 21-15 records EVT-01`). Feature-003's tests giver hver sin atlet en kopi af den importerede 5k-2026 og SVC-01 dagens dato som parameter; scenariet "The training plan is created when the first goal is set" og reglen om "Run longer" uden racespecifik fase og taper kræver, at planer bygges fra bunden, og er slået fra med en begrundelse (`@Disabled`). Feature-003 SVC-01 kan genberegne den foruddefinerede atlets 5k-2026 under testkørslen, så Feature-004's view-tests læser en kopi af den, og importtesten læser streamens første EVT-02. Da flere features har samme element-ID'er, nævner testene featuren, hvor det kan forveksles (f.eks. "Feature-002 SVC-01").

## Struktur

```
src/main/kotlin/dk/nextstep/runningcoach/
  eventstore/                          event store: append og læs streams, 409 ved samtidige skrivninger
  garminconnect/                       EXT-01 "Garmin Connect": anti-corruption layer'et (interfacet GarminConnect og HttpGarminConnect)
  athleteprofile/Vdot.kt               VDOT-formlen fra Feature-007 (CMD-02), som Feature-006 også bruger til den forudsagte tid (B12)
  athleteprofile/managerunningprofile/ Feature-002: CMD-01–CMD-04, SVC-01, zoneberegningen og VIEW-01; folden af Athlete læser også Feature-007's EVT-02–EVT-04
  athleteprofile/managegoals/          Feature-006: AGG-01–AGG-03 Goal, CMD-01–CMD-04, SVC-01 "Set default goal" og VIEW-01
  athleteprofile/approveltafterrace/   Feature-007: AGG-01 Race, CMD-01–CMD-04, SVC-01 "LT estimator", VIEW-01 "Race result" og VIEW-02 "LT proposal"
  athleteprofile/managegarminconnectaccount/ Feature-008: AGG-02/AGG-03 Athlete Settings, CMD-01–CMD-03, SVC-02/SVC-03 "Garmin Connect Service", den krypterede nøgle og VIEW-01 "Athlete Settings"
  trainingplan/calculatetrainingplan/  Feature-003: AGG-03 Training plan, AGG-02 Workout, EVT-02, importen af 5k-2026, SVC-01 "Training plan engine" (TrainingPlanEngine), CMD-01 (CalculateWorkouts og WorkoutZones) og CMD-02 (PlanBlocksAndWeeks)
  trainingplan/completeworkout/        Feature-004: CMD-01–CMD-04, EVT-02–EVT-05, AGG-03/AGG-04, Garmin-listen og læsesiden til VIEW-01/VIEW-03
  usermanagement/                      Feature-001: static login, login-side, remember-me-cookie og CSRF
src/main/resources/
  db/migration/                        Flyway-migrationer (V1__events.sql, V2__garmin_connect_keys.sql)
  seed/                                training planen 5k-2026 fra det gamle web-program
  pages/login.html                     login-siden
  static/                              web-appen: index.html, app.js, app.css (designsystemets CSS), ikoner og manifest
src/test/kotlin/…                      integrationstest mod Postgres i Testcontainers og en falsk Garmin (garminconnect/FakeGarminConnect.kt)
```

Pakkerne følger bounded contexts (Athlete Profile, Training Plan, User Management) og use cases, og koden nævner element-ID'erne, så den kan føres tilbage til modellen.

### Event store

Tabellen `events` har `position` (global rækkefølge), `stream_id`, `version`, `type`, `data` (jsonb) og `recorded_at`. Den unikke nøgle på (`stream_id`, `version`) giver optimistic concurrency, og en trigger afviser `UPDATE` og `DELETE`.

| Stream | Events |
|---|---|
| `training-plan:<id>` | `TrainingPlanUpdated` (Feature-003 EVT-02) med hele training planen (også Primary goal), alle workouts med ID og trinenes zone, og `athlete`: brugernavnet på den atlet, planen hører til. Streamens første EVT-02 er den importerede udgave, som SVC-01 beregner ud fra; den seneste er den gældende. Den importerede 5k-2026 uden `athlete` (fra før motoren) hører til den foruddefinerede atlet |
| `workout:<workout-ID>` | `WorkoutCompleted` (EVT-02), `WorkoutCompletedWithGarminActivity` (EVT-04) med AGG-03 Completed activity fra Garmin i `completedActivity` (bl.a. `garminActivityId`, som markerer aktiviteten som valgt), `WorkoutCompletedManually` (EVT-05) og `WorkoutCompletionUndone` (EVT-03). AGG-03 og AGG-04 er samme concept, Completed activity, og ligger i workoutens stream, så CMD-02 fjerner dem |
| `athlete-profile:<brugernavn>` | Feature-002: `LtUpdated` (EVT-02), `WeeklyDistanceSet` (EVT-03), `AvailableDaysSet` (EVT-04) og `AthleteZonesCalculated` (EVT-05). Feature-007: `LtProposed` (EVT-02) med Proposed LT HR, Proposed LT Pace og løbet, `LtApproved` (EVT-03, Feature-002's stimulus EVT-07) med den nye LT HR og LT pace og `LtRejected` (EVT-04). Feature-002's AGG-01 til AGG-04 og Feature-007's AGG-02 og AGG-03 er samme concept, Athlete, og deler stream. Atletens nuværende LT er seneste `LtUpdated` eller `LtApproved` (max HR bevares) |
| `race:<brugernavn>` | Feature-007: `RaceResultRecorded` (EVT-01, AGG-01 Race: distance, `distanceInKm`, dato, finishing time og average HR). Race er sit eget concept og har sin egen stream |
| `athlete-settings:<brugernavn>` | Feature-008: `GarminConnectApiKeyUpdated` (EVT-02) med `key` (id på den krypterede nøgle, aldrig selve nøglen) og `expiry`, `GarminConnected` (EVT-01), `GarminConnectionFailed` (EVT-03) med begrundelsen og `GarminConnectAccountConnected` (EVT-04, AGG-03: Key, Expiry og Connected). AGG-02 og AGG-03 er samme concept, Athlete Settings |
| `goal:<brugernavn>` | Feature-006: `PrimaryGoalSet` (EVT-02 og EVT-05, samme concept) med distance, dato, Plan start og target time, `TestRacesPlanned` (EVT-03) med alle testløb og `PrimaryGoalRemoved` (EVT-04). AGG-01 til AGG-03 er samme concept, Goal, og deler stream |

Tabellen `garmin_connect_keys` (V2__garmin_connect_keys.sql) har atletens Garmin Connect API keys: `id`, `username`, `encrypted` (AES-256-GCM med `RUNNINGCOACH_GARMIN_ENCRYPTION_KEY`, 12 bytes nonce + ciphertext og tag, id og brugernavn som associated data) og `created_at`. Nøglen ligger ikke i et event, heller ikke krypteret, fordi event store er append-only, og en afvist nøgle skal kasseres: SVC-02 sletter rækken, før EVT-03 gemmes, og SVC-03 sletter en tidligere forbundet nøgle, når en ny er forbundet.

### Garmin Connect (EXT-01)

`garminconnect/` er anti-corruption layer'et, som SVC-02/SVC-03's beskrivelse nævner: interfacet `GarminConnect` med domænetyperne `GarminActivity` og `GarminInterval` og HTTP-implementeringen `HttpGarminConnect`. Garmins JSON, stier og fejlkoder kommer ikke længere ind i appen. Nøglen byttes til et adgangstoken (`POST /personalapitoken-service/personal-api/personal-api-key/token` med `Authorization: ApiKey <nøglen>`); tokenet gælder 24 timer, kan ikke fornyes og holdes kun i hukommelsen. Nøglen og tokenet står aldrig i en log, en fejlbesked, et event eller et API-svar.

| Kald | Bruges til | Kilde |
|---|---|---|
| `POST /personalapitoken-service/personal-api/personal-api-key/token` | Nøglen → adgangstoken (svaret er tokenet som tekst, en JWT med `exp`) | Garmins dokumentation og officielle Python-klient |
| `GET /userprofile-service/userprofile/settings` | Feature-008 CMD-01 "Get userprofile/settings" | Garmins officielle Python-klient (github.com/garmin/connect-personal-api-python) |
| `GET /activitylist-service/activities/search/activities?start&limit&startDate&endDate` | Garmin-listen | Samme |
| `GET /activity-service/activity/{id}` | CMD-03: aktiviteten med `summaryDTO` og `splitSummaries` | Samme (stien); felterne er ikke dokumenteret |
| `GET /activity-service/activity/{id}/workouts` | AGG-03's Workout name | Samme (stien); felterne er ikke dokumenteret |

Felterne i Garmins svar læses efter Garmin Connects kendte format (f.eks. `activityType.typeKey`, `startTimeLocal`, `distance` i meter, `averageSpeed` i m/s, `directWorkoutRpe`, `directWorkoutFeel`, `directWorkoutComplianceScore`, `lactateThresholdBpm`, `lactateThresholdSpeed` og `splitSummaries` med `splitType` `INTERVAL_*`). De er ikke verificeret mod den rigtige Personal API; et felt, der mangler, bliver tomt. 401/403 betyder, at Garmin afviser nøglen; andre fejl, at Garmin ikke kan nås.

### Feature-008 og Feature-004's Garmin-del: valg, som featurene ikke siger

Featurene er implementeret, som de står. Hvor de ikke siger nok, er den mindste løsning valgt; valgene er forslag til modellen:

- **Kan Garmin ikke nås**, når nøglen tjekkes, giver det også EVT-03 "Garmin connection failed", og nøglen kasseres (modellen har kun EVT-01 og EVT-03). VIEW-01 beder atleten taste den igen senere.
- **En ny nøgle**, Garmin afviser, kasseres; en tidligere forbundet nøgle bruges stadig. En ny nøgle, Garmin accepterer, afløser den forbundne, som kasseres.
- **Udløbsdatoen** bruges: efter den viser Garmin-listen "Connect Garmin again" uden at kalde Garmin, og VIEW-01 viser, at nøglen er udløbet. Afviser Garmin nøglen senere (udløbet eller slettet), gemmes intet Event; listen og CMD-03 viser "Connect Garmin again".
- **Kan Garmin ikke nås** fra Garmin-listen eller CMD-03, siger listen det, og CMD-03 svarer 503; atleten kan completere uden Garmin activity (CMD-01).
- **"The last 7 days"** er i dag og de 6 dage før, efter aktivitetens lokale starttid. CMD-03 tager, som listen, kun løb fra de 7 dage; "løb" er Garmins type `running` og dens undertyper (`…_running`, `…_run` eller løb som overordnet type).
- **CMD-03** til en workout, der allerede er completed, afvises (409); CMD-02 skal først fortryde completion. En Garmin activity er valgt, så længe en workout har den som Completed activity; en lås i databasen forhindrer, at to samtidige CMD-03 vælger den samme.
- **AGG-03's felter** fra Garmin: Effort er atletens RPE 1–10 (Garmin gemmer 10–100), Feel 0–100 (vises som Very weak, Weak, Normal, Strong og Very strong), Compliance i procent, LT HR og LT pace fra aktiviteten, hvis Garmin har dem, og Intervals fra Garmins opsummering af intervallerne (Warm-up, Run, Recovery, Rest og Cool-down; Garmins løb/gang-detektion er ikke intervaller).
- **Inputvalidering af CMD-02**: nøglen er synlige ASCII-tegn uden mellemrum (den sendes i en HTTP-header) og højst 1024 tegn; udløbsdatoen er en dato, der ikke er passeret.
- **Feature-007 VIEW-02** viser stadig kun den tastede Completed activity (AGG-04) for threshold-workouts, ikke Garmins.

### Feature-003: valg, som featuren ikke siger

Valgene nedenfor gælder genberegningen af den importerede 5k-2026. Planer, der bygges fra bunden, følger `../TrainingParadigme/Plan-regler.md`, og de valg, kvalitetssikringen førte til (R-21, R-42, R-44, R-53, R-72 og K-03), står dér.

Featuren er implementeret, som den står, inden for omfanget i resolved question 9. Hvor den ikke siger nok, er den mindste løsning valgt; valgene er forslag til modellen:

- **Første version**: SVC-01 bygger ikke blokke, uger og workouts fra bunden. Den regner altid ud fra den importerede udgave af atletens training plan (streamens første EVT-02) og atletens nuværende zoner, mål og testløb. Har atleten ingen training plan, gør SVC-01 intet.
- **Stimuli og én beregning pr. Save (B6)**: SVC-01 læser stimuli i atletens streams (`AthleteZonesCalculated`, `WeeklyDistanceSet` og `AvailableDaysSet` i `athlete-profile:<brugernavn>`; `PrimaryGoalSet`, `TestRacesPlanned` og `PrimaryGoalRemoved` i `goal:<brugernavn>`). Et stimulus er nyt, når det er gemt efter training planens seneste EVT-02 (eventenes globale position). `GET /api/training-plan` lader SVC-01 reagere på nye stimuli, før planen vises, og web-appen henter training planen igen efter hvert Save i Profile og Goals og efter "Approve LT". Kommandoerne i et Save udføres én ad gangen, og planen hentes først efter den sidste, så den beregnes én gang med alle ændringerne. Det tåler en genstart, fordi "nyt" kommer fra event store. Er det primære mål fjernet, og "Run longer" endnu ikke sat, venter SVC-01. EVT-02 gemmes ved hver beregning, også når intet er ændret, så det markerer, hvilke stimuli der er beregnet.
- **Fra næste mandag**: dage før mandagen efter `date` (dagens dato hos atleten) og dage med en gennemført workout (Feature-004) beholder den nuværende plans workouts; uger før den mandag beholder Volume og Label. Ingen feature har en skadestatus, så undtagelsen "except when the injury status changes" er ikke bygget.
- **Trinenes zone**: de importerede trin har ingen Zone. Zonen findes i zonerne fra Athlete-zones.md (LT HR 169, LT pace 4:29, max HR 189): midten af trinets pace skal ligge i præcis én zone med pace; ellers skal midten af pulsen ligge i præcis én zone med puls. 20″ i 10-20-30 ("4:50–5:15", "Styres ikke på 20″") og 10-20-30-workouternes egen pace og HR ("4:50–5:15", "Op mod 169") ligger ikke i en zone og bliver, som de er. Strides ("~3:45–4:00") og mile-testen ligger i Over LT2, 5 km-testens 4:15 i "korte threshold-stykker" (LT pace −10–15″), og rolig tempo (4:39–4:44) og opvarmning (5:45–6:15) placeres efter deres puls.
- **Pace og HR fra de nye zoner**: et trin med en zone får pace og HR med samme placering i zonen. Alle pacezoner er LT pace plus en fast forskel, så hver pace flyttes lige så meget som LT pace. Pulstal, der er zonegrænser, bliver de nye grænser; max HR bliver den nye max HR; andre pulstal (f.eks. "<140") beholder deres procent af LT HR. Workoutens egen pace og HR beregnes på samme måde.
- **Tekster**: Summary, trinenes Note, Splits (tid + LT pacens ændring × distancen), Target time og Garmin note gentager pace, HR og den forventede tid og følger med. Control rules (f.eks. "Pulsen må højst nå 169") ændres ikke.
- **Testløb**: med et primært mål er planens testløb atletens (Feature-006 AGG-02). One mile bygges som den importerede "Mile-test" (Training-MileTest.md) og 5 km som den importerede "5 km-test" (Training-5KTest.md) med typen Test race. 10 km og Half marathon har ingen definitionsfil og placeres ikke. Testløbet tager pladsen for kvalitetspasset (Speed, Threshold eller Tempo) på sin dag; ellers fjernes ugens første kvalitetspas. Dagen før beholder kun et roligt løb eller et morgenløb (ellers hvile). Et importeret testløb, som atleten ikke har planlagt, giver pladsen tilbage til speed-passet fra den nærmeste uge, der ikke er en deload-uge. Uden et primært mål bliver de importerede testløb.
- **Restitution** efter et testløb (Training-Recovery.md, Dosering): recovery-dagene lige efter (One mile 1, 5 km 2, 10 km 3, Half marathon 5), hvor dagen efter er hvile og de næste kun beholder et valgfrit morgenløb; derefter bliver et kvalitetspas før første tilladte dag (dag 3, 4, 5 eller 8) til et roligt løb: ugens første Easy-pas.
- **Primært mål**: kun den importerede plans løb kan være det primære mål: 5 km lørdag 23. januar 2027. Så er løbet planens sidste workout, og dagene efter er hvile. Andre mål (en anden distance eller dato eller "Run longer") gemmes som AGG-03 Primary goal, men ugerne, race-ugen og løbet bliver som importeret.
- **CMD-02**: blokke, deload-uger og race-ugen er den importerede plans. En uge med et nyt testløb får testløbets titel som Label, og en uge, der mister sit testløb, mister sin Label. Volume er summen af ugens distancer uden morgenløb, rundet til hele km (resolved question 4).
- **ID'er**: en importeret workout beholder sit ID. En workout, SVC-01 placerer (testløb, speed-pas eller roligt løb), får et fast ID ud fra training planen, dagen, typen og titlen (UUID v3), så den får samme ID ved næste beregning.
- **Atletens training plan**: EVT-02 har `athlete` (brugernavnet). Appen viser stadig den training plan, der senest fik EVT-02 (Feature-001: én atlet).

### Feature-006: valg, som featuren ikke siger

Featuren er implementeret, som den står. Hvor den ikke siger nok, er den mindste løsning valgt; valgene er forslag til modellen:

- **Plan start** sættes af det første CMD-01 (mandagen efter dagens dato; en mandag giver den følgende mandag) og bevares, når målet udskiftes eller fjernes. Der startes ikke en ny plan, når målets dato er passeret.
- **Planens længde i uger** er antallet af uger fra Plan start til og med ugen med målet (5 km lørdag 23. januar 2027 fra mandag 2. november 2026 giver 12 uger). Reglen om mindst 4 uger regnes i dage (mindst 28).
- **"Run longer"** har ingen løbsdistance, så reglen om testløb, der er længere end målet, gælder ikke for den, og den har ingen forudsagt tid eller target time. Atleten kan ikke vælge "Run longer" med CMD-01 og ikke ændre dens dato; et nyt mål med CMD-01 erstatter den.
- **CMD-01 tjekker kun** Plan start + 28 dage og 28 dage efter sidste testløb (som featuren siger). Flytter et nyt mål et længere testløb ind i de sidste 8 uger, afvises CMD-01 ikke; VIEW-01 viser testløbet med begrundelsen.
- **Dato i fortiden**: der er ingen regel om, at målet eller testløb ligger efter i dag.
- **Den aktuelle LT pace** til den forudsagte tid er den, de seneste zoner (Feature-002 EVT-05) er beregnet fra, ellers seneste EVT-02 "LT updated".
- **Save** udfører CMD-03 først og CMD-01 før CMD-02, medmindre det nye mål ligger under 28 dage efter et gemt testløb; så gemmes testløbene først.

### Feature-007: valg, som featuren ikke siger

Featuren er implementeret, som den står. Hvor den ikke siger nok, er den mindste løsning valgt; valgene er forslag til modellen:

- **Et løb** er et testløb eller det primære mål i atletens Goal (Feature-006), kendt på distance og dato. "Run longer" har ingen løbsdistance og er ikke et løb. CMD-01 tager kun et løb, der er løbet (dato på eller før i dag), og som ikke har et resultat; et resultat kan ikke rettes.
- **VIEW-01 vises** under fanen Goals (`#/race-result`), og Today viser en besked fra dagen efter løbet, til resultatet er registreret. VIEW-01 viser løb fra og med løbsdagen.
- **LT HR** foreslås kun fra distancerne 10 km og Half marathon; et primært mål med en distance i km giver kun LT pace, også når det er 10 km. Har forslaget kun LT pace, bevarer CMD-03 den nuværende LT HR (EVT-03 har altid både LT HR og LT pace). Uden en nuværende LT HR afvises CMD-03.
- **Et nyt forslag** erstatter et forslag, der venter; CMD-03 og CMD-04 gælder altid det seneste.
- **CMD-03 afvises**, når zonerne ikke kan beregnes ud fra den nye LT (f.eks. LT HR over max HR), så EVT-03 altid følges af Feature-002 EVT-05. VIEW-02 viser begrundelsen.
- **"The threshold activities of the last weeks"** er de gennemførte workouts af typen Threshold i den aktuelle training plan de seneste 4 uger, med den planlagte pace og HR og den Completed activity, atleten har tastet (Feature-004 AGG-04). Completed activity fra Garmin (AGG-03) vises ikke her endnu.
- **Inputvalidering**: finishing time er hele sekunder over 0, average HR et helt tal over 0, og en finishing time, der er så lang, at VDOT-formlen ikke giver en pace, afvises.
- **Training planen** genberegnes fra næste mandag efter EVT-03: EVT-03 → Feature-002 EVT-05 → Feature-003 SVC-01 (stimulus EVT-08).

Completion hører til workoutens ID og overlever derfor en genberegning af training planen. Completed activity (AGG-04) ligger i workoutens stream, så CMD-02 fjerner den sammen med completion. Completions fra den tidligere version, der var gemt pr. training plan, uge og dag (`workout:<plan>:<uge>:<dag>`), bruges ikke længere.

### Web-appen

Efter et Save i Profile og Goals og efter "Approve LT" henter web-appen training planen igen (Feature-003 SVC-01 beregner den én gang, B6), så Today og Plan viser den nye plan; dialogerne i Profile og Goals siger "The training plan is being calculated.".

`static/index.html` og `static/app.js` følger skærmene og navigationen i `../WebApp/ApplicationStructure.md`, og `static/app.css` er den kanoniske CSS fra `../WebApp/DesignSystem.md` med få tilføjelser nederst (fire faner i bundmenuen, formularfelter, dialogen, Goals' testløbsrækker og plan og Garmin-listens rækker). Goals bruger farven for Test race/Race (`--test`) til testløb og det primære mål, og det gør Race result og LT proposal også (Feature-007); threshold-workouts i LT proposal har farven for Threshold. Garmin-listens rækker har farven for Long run, og en forbundet Garmin Connect i Athlete settings har farven for completed. Teksterne er på engelsk (Feature-004, B4); workouternes indhold er på dansk, som i training planen. Der er ingen service worker: completion gemmes på serveren, og appen kræver forbindelse.
