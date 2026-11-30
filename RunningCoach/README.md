# Running Coach – app

Running Coach: Kotlin, Spring Boot 4.1, Java 21 and PostgreSQL 17, with a web app (single-page app) in English that Spring Boot serves. All state is stored as events in a single append-only table (`events`), and Flyway creates the table at startup.

NextStep is three IT systems (`../ProducktOwner/systems/`) built from this one codebase and run as three apps with a Spring profile each – **Administration** (users, login, password reset, admin pages, privacy policy), **Athlete** (the app on the athlete's phone) and **Coach** (training plans and coach feedback) – with RabbitMQ as the event river between them and Caddy in front. Without a profile all three run together in one process on one database, as in `bootRun` and the tests. See "Architecture: three apps".

The code is written from the features in `../ProducktOwner/contexts/*/features/`. This slice covers:

- **Feature-004 "Complete workout"**: VIEW-01/VIEW-03 "Training plan" with the filters Today, Week and Workout; CMD-01 "Mark workout completed" → EVT-02 "Workout completed"; CMD-03 "Complete with Garmin activity" → EXT-01 "Garmin Connect" → AGG-03 Completed activity (the fields from Garmin, B15) → EVT-04 "Workout completed with Garmin activity" with the Garmin list (the athlete's runs from the last 7 days that have not been chosen) and VIEW-04 "Completed activity"; CMD-02 "Undo workout completion" → EVT-03 "Workout completion undone"; VIEW-05 "Manual complete workout" → CMD-04 "Set completed activity details" → AGG-04 Completed activity (Duration, Distance) → EVT-05 "Workout completed manually"; VIEW-06 shows the stored Completed activity. Completion is stored on the server and belongs to the workout's ID (B1, B2).
- **Feature-001 "Create user"** (version 28, Administration): the predefined user `toke@loenbro.dk` with the static login, and Create user: VIEW-01 "New user" (`/new-user`, linked from the login page) → CMD-02 "Create user" → EVT-02 "User created" (stream `user:<username>`, the password only as a BCrypt hash) or EVT-03 "Create user failed" (the reasons, not stored).
- **Feature-014 "Create athlete"** (Athlete): an athlete is not a user but has one. SVC-01 "Create athlete" reacts to the stimulus EVT-01 "User created" (in the same process or from the river) → CMD-01 → AGG-01 Athlete → EVT-02 "Athlete created" (stream `athlete:<username>`). The username is an email address and unique regardless of case; the password is 12 to 128 characters (B16). The athlete logs in on the login page and stays logged in with a cookie (B3).
- **Feature-010 "Reset password"**: VIEW-01 "Users" (`/admin/users`, only for the admin: the predefined user) lists the created users → CMD-01 "Reset password" → EVT-01 "Password reset" (in the user's stream, the new password only as a BCrypt hash) or EVT-02 "Reset password failed" (the reasons, not stored). The predefined user's password is set outside the app. After a reset only the new password works, and remember-me cookies from before stop working.
- **Feature-013 "Read privacy policy"**: VIEW-01 "Privacy policy" (`/privacy`, open without login, no third-party resources) – an information view linked from "New user" and from the bottom of the "Profile" tab. Heart rate, LT, zones and completed workouts are treated as health data (GDPR article 9). Open questions: explicit consent at Create user, erasure in the append-only event store, and the data controller's details (placeholders on the page).
- **Feature-011 "View athlete statistics"**: VIEW-01 "Statistics" (the "Statistics" tab, right of "Goals") only shows information: plan compliance up to and including today (workouts, distance and quality workouts, without recovery runs), the planned and the run km per week, and the weekly training load. The load is Garmin's Training load, or estimated as minutes × a factor for the workout type when there is none. A warning shows early signs of overload when the last 7 days are more than 1.3 times the average of the last 28 days, once the plan has run for 28 days.
- **Feature-012 "Coach feedback on completed workout"** (version 3): SVC-01 "Coach" reacts in the background to Feature-004 EVT-04/EVT-05 (or the athlete asks with "Get coach feedback") and performs CMD-01 "Assess workout" → EVT-03 "Workout assessed" by `TrainingParadigme/Feedback-rules.md` (verdict, findings, data basis, not assessed). SVC-02 "Feedback writer" then writes the feedback from templates (CMD-03) or with AI (CMD-02 → EXT-01 "Claude", the athlete's own AI API key) → EVT-04/EVT-05 "Coach feedback written". All feedback is kept on the Completed activity in Coach's stream `coach-feedback:<workout-ID>` with the version of the completion it assesses and its feedback model (Templates or AI, the AI model and the reason when AI was not used); the workout shows the latest.
- **Feature-003 "Calculate training plan"** (version 34): AGG-03 Training plan and AGG-02 Workout. SVC-01 "Training plan engine" reacts to stimuli from Feature-002 and Feature-006 and always builds the training plan from scratch according to `../TrainingParadigme/Plan-rules.md` (CMD-02 "Plan blocks and weeks" and CMD-01 "Calculate workouts" → EVT-02): blocks and weeks (`PlanWeeks`), days, runs, recovery and distribution of volume (`BuildTrainingPlan`) and workouts according to the definition files (`Sessions`). Each plan is checked against the paradigm with the checks K-01 to K-27 (`ParadigmChecks`) and stored with a quality report, which the Plan tab shows below the week. The parameters are in `PlanRules`. A training plan requires a primary goal, LT, available days and weekly distance; until then `GET /api/training-plan` answers 204, and Today shows what is missing (`GET /api/training-plan/missing`). The former 5 km program (5k-2026) has been removed from the solution; plans from before version 31 that are still in the event store are not used.
- **Feature-002 "Manage athlete running profile"**: VIEW-01 "Athlete running profile" (the "Profile" tab) with CMD-01 "Set LT HR and LT Pace" → EVT-02 "LT updated", CMD-02 "Set current weekly distance" → EVT-03 "Weekly distance set" and CMD-03 "Set available days" → EVT-04 "Available days set". SVC-01 "Athlete zones calculator" reacts to EVT-02 and executes CMD-04 "Calculate athlete zones" → EVT-05 "Athlete zones calculated" with heart rate and pace zones and the HR zones Z1–Z5. If the athlete has no running profile at startup, the start values from Feature-001 are stored: LT HR 169, LT pace 4:29/km, max HR 189 and 25 km per week. SVC-02 "Weekly distance calculator" reacts to completed workouts (Feature-004 EVT-03/EVT-04/EVT-05) and records EVT-06 "Weekly distance calculated": the average run km of the latest 4 complete weeks with completed workouts (at least 2, recovery runs not counted, whole km). A weekly distance the athlete enters applies until there are 2 complete weeks after it. The plan's start volume stays locked (Plan-rules.md R-20), and the plan only adapts down when the athlete runs less than 80 % of the planned volume in 2 complete weeks in a row (R-27).

- **Feature-006 "Manage goals"**: VIEW-01 "Goals" (the "Goals" tab) with CMD-01 "Set primary goal" → EVT-02 "Primary goal set", CMD-02 "Plan test races" → EVT-03 "Test races planned" CMD-03 "Remove primary goal" → EVT-04 "Primary goal removed" and CMD-05 "Set plan start" → EVT-06 "Plan start set" (a Monday on or after today; version 13). SVC-01 "Set default goal" reacts to EVT-04 and executes CMD-04 "Set primary goal" → EVT-05 "Primary goal set" with the default goal "Run longer" on the same date. VIEW-01 shows the goal, the test races in date order with the weeks between them and to the goal, the plan's length in weeks and the target time next to the predicted time based on the current LT pace (the VDOT formula from Feature-007, B12).

- **Feature-007 "Approve LT after race"**: VIEW-01 "Race result" (`#/race-result`) with CMD-01 "Record race result" → AGG-01 Race → EVT-01 "Race result recorded". SVC-01 "LT estimator" reacts to EVT-01 and executes CMD-02 "Estimate LT" → AGG-02 Athlete → EVT-02 "LT proposed" with LT pace from Jack Daniels' VDOT and LT HR from 10 km (average HR) or half marathon (average HR / 0.96), rounded to whole seconds and whole beats. EVT-02 leads to VIEW-02 "LT proposal" (`#/lt-proposal`), where the athlete executes CMD-03 "Approve LT" → AGG-03 Athlete → EVT-03 "LT approved" or CMD-04 "Reject LT" → EVT-04 "LT rejected". EVT-03 is the stimulus EVT-07 in Feature-002: Feature-002 SVC-01 calculates the zones (EVT-05), and Feature-002 VIEW-01 and Feature-006's predicted time follow the approved LT.

- **Feature-008 "Manage app settings"** (version 18): VIEW-01 "Athlete Settings" (`#/settings`, opened from the "Profile" tab) with CMD-02 "Set Garmin Connect API key" → AGG-02 Athlete Settings → EVT-02 "Garmin Connect API key updated". SVC-02 "Garmin Connect Service" reacts to EVT-02 and executes CMD-01 "Get userprofile/settings" in EXT-01 "Garmin Connect" → EVT-01 "Garmin Connected" or EVT-03 "Garmin connection failed" (the key is discarded, and VIEW-01 shows why). SVC-03 "Garmin Connect Service" reacts to EVT-01 and executes CMD-03 "Update Athlete settings" → AGG-03 → EVT-04 "Garmin Connect account connected". The key is stored encrypted and is never shown again.
- **Feature-016 "Manage health data consent"** (Athlete): the consent to health data (GDPR article 9) is optional on "New user" and can be withdrawn and given again under Athlete Settings (`/api/health-data-consent`, event `HealthDataConsentSet` in `athlete:<username>`). Without it the health features are paused: completing with Garmin, a file or details, setting LT and recording race results answer `409` with `code` = `HEALTH_DATA_CONSENT_REQUIRED`; zones, LT estimate, weekly distance, the training plan and coach feedback are not calculated; the views hide the health data (`healthDataPaused`). The predefined athlete's starting values are stored when it gives the consent.
- **Feature-017 "Set AI API key"** (Coach, admin only): the admin sets NextStep's OpenAI API key on the page "AI settings" (Profile → "AI settings", `#/admin/ai`, API `/api/coach/admin/ai-settings`). It is stored encrypted in the table `ai_api_key` and never shown again; until it is set, `RUNNINGCOACH_OPENAI_API_KEY` is used, and without any key the feedback is written from templates.
- **Feature-015 "Manage coach feedback settings"** (Coach): VIEW-01 "Coach feedback settings" (on the Athlete settings page) → CMD-01 "Set coach feedback" → AGG-01 Coach feedback settings → EVT-01 "Coach feedback set" (stream `coach-settings:<username>`): the athlete's consent to coach feedback with AI (version 3; also given on "New user"). NextStep uses one key of its own (Feature-017); the athletes' own AI keys were dropped (V5).

Feature-006's EVT-02, EVT-03, EVT-04 and EVT-06 are stimuli to Feature-003 SVC-01 (EVT-09, EVT-10, EVT-11 and EVT-12), and Feature-007's EVT-03 "LT approved" leads via Feature-002 EVT-05 to EVT-08, so the training plan is recalculated from the next Monday after an approved LT. SVC-01 reads stimuli in the streams `athlete-profile:<username>` and `goal:<username>`; Athlete Profile does not know the training plan. In the Coach app `TrainingPlanTrigger` reacts when those streams arrive from the river (2 seconds after the latest change); with all apps in one process the plan is calculated when it is read.

## Prerequisites

- JDK 21
- Docker Desktop (for Postgres and for the tests)

Gradle does not need to be installed: the wrapper (`gradlew`, `gradlew.bat`) downloads Gradle 9.8.2 and checks its SHA-256.

```powershell
winget install --id Microsoft.OpenJDK.21 -e
```

```powershell
winget install --id Docker.DockerDesktop -e
```

## Start Postgres

From this folder:

```powershell
docker compose up -d
```

The database listens only on `127.0.0.1:5432`. Username, password and database are all called `runningcoach`; they are local dev values. Stop with `docker compose down` (data is kept in the volume `postgres-data`; `docker compose down -v` deletes it).

## Environment variables

The app does not start without three environment variables. None of them – nor the password – may be written in the repo.

| Variable | Content |
|---|---|
| `RUNNINGCOACH_LOGIN_PASSWORD_HASH` | BCrypt hash of the password for `toke@loenbro.dk` |
| `RUNNINGCOACH_REMEMBER_ME_KEY` | Secret key (at least 32 characters) that the login cookie is signed with |
| `RUNNINGCOACH_GARMIN_ENCRYPTION_KEY` | 32 random bytes in base64 (44 characters) that the athlete's Garmin Connect API key is encrypted with (Feature-008) |

1. Make the hash. The command asks for the password, so it does not end up in the shell history:

   ```powershell
   docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 ""
   ```

   It prints `:$2y$12$…`. The hash is everything after the colon.

2. Make the key (64 random characters):

   ```powershell
   $b = New-Object byte[] 48; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

3. Make the encryption key for Garmin (32 random bytes in base64):

   ```powershell
   $b = New-Object byte[] 32; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

   In Git Bash: `openssl rand -base64 32`.

4. Set the variables in the same terminal the app is started from. Use single quotes, because the hash contains `$`:

   ```powershell
   $env:RUNNINGCOACH_LOGIN_PASSWORD_HASH = '<the hash>'
   $env:RUNNINGCOACH_REMEMBER_ME_KEY = '<the key>'
   $env:RUNNINGCOACH_GARMIN_ENCRYPTION_KEY = '<the encryption key>'
   ```

   In Git Bash: `export RUNNINGCOACH_LOGIN_PASSWORD_HASH='<the hash>'` etc.

If the password (new hash) or the key changes, all login cookies become invalid, and the athlete must log in again. If the encryption key changes, the stored Garmin Connect API key can no longer be read: the Garmin list shows "Connect Garmin again", and the athlete must enter a new key in Athlete settings.

`RUNNINGCOACH_GARMIN_BASE_URL` moves the Garmin Connect Personal API (default `https://personal.connectapi.garmin.com`), e.g. to a fake Garmin on `http://127.0.0.1:<port>` when the app is being tried out.

The database can be moved with `RUNNINGCOACH_DB_URL`, `RUNNINGCOACH_DB_USERNAME` and `RUNNINGCOACH_DB_PASSWORD`; without them, Postgres from `docker-compose.yml` is used.

## Run the app

```powershell
.\gradlew.bat bootRun
```

In Git Bash: `./gradlew bootRun`. Another port: `.\gradlew.bat bootRun --args='--server.port=8089'`.

No training plan is imported. Set a primary goal (Goals) and available days (Profile), and the engine builds the plan.

## Run in Docker

`docker-compose.yml` runs NextStep as in "Architecture: three apps": Postgres, RabbitMQ, the three apps (one image, `nextstep-app`) and Caddy. Everything except Postgres has the profile `app`, so `docker compose up -d` still starts only Postgres for `bootRun`. The `Dockerfile` builds the jar with the Gradle wrapper (without the tests) and runs it on a Java 21 JRE as a non-root user.

Besides the three environment variables above, the stack needs `RUNNINGCOACH_RABBITMQ_PASSWORD`: the password of the RabbitMQ user `nextstep`, also for the management UI. Keep it with the others, e.g. in `~/.config/runningcoach/env`, then build and start:

```bash
set -a; . ~/.config/runningcoach/env; set +a
docker compose -p runningcoach --profile app up -d --build
```

| Address | What |
|---|---|
| http://localhost:8080 | NextStep through Caddy (also http://nextstep with the local DNS) |
| http://localhost:15672 | RabbitMQ management: exchanges, queues, messages and consumers (user `nextstep`) |

The apps use their own databases on the Postgres server: `nextstep_admin`, `nextstep_athlete` and `nextstep_coach` (created by `docker/postgres-init/` when the volume is new). `bootRun` uses `runningcoach`. The servers run in the time zone Europe/Copenhagen. Follow a log with `docker compose -p runningcoach logs -f athlete`. Do not run `bootRun` on port 8080 at the same time.

**From one database to three.** `deploy/migrate-to-three-apps.py` moved the data in `runningcoach` into the three databases on 14 November 2026 (see the script for what it moves). Run it only on empty databases, before the apps start the first time. The database `runningcoach` is kept unchanged as a backup.

## Deploy to Hetzner

In production NextStep runs on one Hetzner Cloud server (CPX22: 2 vCPU, 4 GB RAM) with Caddy, Administration, Athlete, Coach, RabbitMQ and Postgres in Docker Compose, as in "Architecture: three apps". The three apps are one image with a Spring profile each and get at most 512 MB heap each. The files are in `deploy/`:

| File | What it does |
|---|---|
| `compose.prod.yml` | Caddy, the three apps, RabbitMQ and Postgres (a database per app). Only Caddy has open ports (80 and 443); RabbitMQ's management UI listens on the server's localhost only |
| `Caddyfile` | HTTPS with a certificate from Let's Encrypt for the domain in `RUNNINGCOACH_DOMAIN`, the routing by path and the shared login (the same as `docker/Caddyfile`) |
| `.env.example` | The values the server needs; copied to `.env` on the server |
| `deploy.sh` | Pulls the image from GitHub Container Registry, moves the data the first time (`migrate-to-three-apps.py`) and starts the apps; `runningcoach-deploy.timer` runs it every 5 minutes |
| `migrate-to-three-apps.py` | Moves the single app's database into the three apps' databases once, before they start (see the script). Needs `python3`, which the server has |
| `backup.sh` | Backs up the databases to a Storage Box with restic; `runningcoach-backup.timer` runs it every night at 03:30 |
| `cloud-init.yml` | Sets up the server when it is created: the user `deploy`, SSH without root and passwords, restic and nightly security updates |

GitHub Actions (`../.github/workflows/running-coach.yml`) runs the tests on every push to `main` that changes `RunningCoach/`, builds the image and pushes it to `ghcr.io/tokeboisen/running-coach` with the tags `latest` and `sha-<commit>` (the first 7 characters). The server pulls `latest` itself, so GitHub needs no access to the server, and SSH stays closed to everyone but you.

### Create the server

1. In the Hetzner Console, create a server: type CPX22, location Nuremberg, image Apps → Docker CE, your SSH key, Backups on, and paste `deploy/cloud-init.yml` into "Cloud config".
2. Create a firewall and apply it to the server. Incoming: TCP 22 only from your own IP, and TCP 80, TCP 443 and UDP 443 from everywhere. Leave outgoing traffic open: the app calls Garmin Connect and Claude. If your IP changes, update the rule; the Console's web console works without SSH.
3. Point the domain at the server: an A record with the server's IPv4 address (and an AAAA record with its IPv6 address).
4. Log in as `deploy`; root cannot log in over SSH:

   ```bash
   ssh deploy@<server>
   ```

### Install Running Coach

From this folder on your machine, copy the files to the server:

```powershell
scp deploy/compose.prod.yml deploy/Caddyfile deploy/.env.example deploy/deploy.sh deploy/migrate-to-three-apps.py deploy/backup.sh deploy@<server>:/opt/runningcoach/
scp deploy/runningcoach-deploy.service deploy/runningcoach-deploy.timer deploy/runningcoach-backup.service deploy/runningcoach-backup.timer deploy@<server>:/tmp/
```

On the server, fill in `.env` (see `.env.example`): the domain, a database password (`openssl rand -hex 32`), a RabbitMQ password (`openssl rand -hex 24`) and the three secrets from "Environment variables" in single quotes. Keep a copy of `.env` in a password manager: without `RUNNINGCOACH_GARMIN_ENCRYPTION_KEY`, the stored Garmin and AI API keys cannot be read after a restore.

```bash
cd /opt/runningcoach
cp .env.example .env && chmod 600 .env && nano .env
sudo mv /tmp/runningcoach-*.service /tmp/runningcoach-*.timer /etc/systemd/system/
sudo systemctl daemon-reload
bash deploy.sh
sudo systemctl enable --now runningcoach-deploy.timer
```

The image is private on GitHub Container Registry until it is made public (on GitHub: Packages → running-coach → Package settings → Change visibility). It contains only the code that is already public in the repository and no secrets. If it stays private, log in on the server with a personal access token (classic) that only has `read:packages`:

```bash
docker login ghcr.io -u tokeboisen
```

Open `https://<the domain>`. Follow an app's log with e.g. `docker compose logs -f athlete` in `/opt/runningcoach` (`.env` sets `COMPOSE_FILE`, so plain `docker compose` uses `compose.prod.yml`). RabbitMQ's management UI (queues, messages, consumers; user `nextstep`) is reached through an SSH tunnel: `ssh -L 15672:localhost:15672 deploy@<server>`, then http://localhost:15672.

### From the single app to three apps

A server that runs the single app from before the split (compose service `app`, database `runningcoach`) is moved like this:

1. Until the files on the server are replaced, the timer keeps pulling `latest` and runs the new image as the single app: without a Spring profile all three apps run in one process on `runningcoach`, without the river. Nothing changes for the athlete.
2. Add `RUNNINGCOACH_RABBITMQ_PASSWORD` to `.env` (`openssl rand -hex 24`), copy the files in `deploy/` to the server (above) and run `bash deploy.sh`. It stops the single app, moves its data into `nextstep_admin`, `nextstep_athlete` and `nextstep_coach`, marks them as migrated and starts the three apps; `--remove-orphans` removes the old container. The database `runningcoach` is kept unchanged.
3. If the move fails, the script drops the new databases again and starts the single app, so the timer simply tries again in 5 minutes; `journalctl -u runningcoach-deploy` shows why. The move was tested locally on a copy of the data, from the old `compose.prod.yml` to the new one.

### Updates and rollback

A push to `main` is live about 5 minutes after GitHub Actions is green; `journalctl -u runningcoach-deploy` shows what the timer did. A version is rolled back by pinning its tag from GitHub Packages. The timer keeps a pinned tag until you follow `main` again:

```bash
bash /opt/runningcoach/deploy.sh sha-1a2b3c4
bash /opt/runningcoach/deploy.sh latest
```

The timer only pulls the apps' image. Caddy, RabbitMQ and Postgres (minor versions of `postgres:17`) are updated by hand, e.g. once a month, with `docker compose pull && docker compose up -d` in `/opt/runningcoach`. A new major version of Postgres requires a dump and a restore. If a file in `deploy/` changes, copy it to the server again and run `bash deploy.sh`; after a change to a unit, run `sudo systemctl daemon-reload` first.

### Backups

Hetzner's Backups copy the whole server every day and keep 7 copies. In addition, `backup.sh` dumps the databases every night (`nextstep_admin`, `nextstep_athlete`, `nextstep_coach` and the old `runningcoach`, one file each) and stores them encrypted with restic on a Storage Box, so the data survives even if the server is lost.

1. Order a Storage Box (BX11) and turn on SSH support in its settings. Its user is called e.g. `u123456`.
2. On the server as `deploy`, make a key and give it to the Storage Box (port 23):

   ```bash
   ssh-keygen -t ed25519 -N "" -f ~/.ssh/storagebox
   ssh-copy-id -p 23 -s -i ~/.ssh/storagebox u123456@u123456.your-storagebox.de
   ```

3. Add the Storage Box to `~/.ssh/config`:

   ```
   Host storagebox
     HostName u123456.your-storagebox.de
     User u123456
     Port 23
     IdentityFile ~/.ssh/storagebox
   ```

4. Make the restic password and create the repository. Keep the password in a password manager too: without it, the backups cannot be read.

   ```bash
   openssl rand -base64 32 > /opt/runningcoach/restic-password && chmod 600 /opt/runningcoach/restic-password
   RESTIC_REPOSITORY=sftp:storagebox:runningcoach RESTIC_PASSWORD_FILE=/opt/runningcoach/restic-password restic init
   ```

5. Run a backup and start the timer:

   ```bash
   bash /opt/runningcoach/backup.sh
   sudo systemctl enable --now runningcoach-backup.timer
   ```

`journalctl -u runningcoach-backup` shows the runs. To be warned when a backup is missing, create a check at e.g. healthchecks.io and put `BACKUP_PING_URL=<the check's URL>` in `/opt/runningcoach/backup.env`.

### Restore

Try a restore once before the data matters. It replaces the three apps' databases with the newest backup (snapshots from before the split hold only `runningcoach.dump`):

```bash
cd /opt/runningcoach
export RESTIC_REPOSITORY=sftp:storagebox:runningcoach RESTIC_PASSWORD_FILE=/opt/runningcoach/restic-password
restic snapshots
docker compose stop administration athlete coach
for db in nextstep_admin nextstep_athlete nextstep_coach; do
  restic dump latest "/opt/runningcoach/backup-dumps/$db.dump" > "/tmp/$db.dump"
  docker compose exec -T postgres dropdb -U runningcoach --force "$db"
  docker compose exec -T postgres createdb -U runningcoach "$db"
  docker compose exec -T postgres pg_restore -U runningcoach -d "$db" < "/tmp/$db.dump"
  # Sends the app's Events to the river again: the others skip copies they already have and get those they miss.
  docker compose exec -T postgres psql -U runningcoach -d "$db" -c "UPDATE river_outbox SET position = 0"
  rm "/tmp/$db.dump"
done
docker compose exec -T postgres psql -U runningcoach -d postgres -c "COMMENT ON DATABASE nextstep_admin IS 'NextStep: migrated from runningcoach'"
docker compose start administration athlete coach
```

The login password, the cookie key and the encryption key are not in the backup; they come from `.env`.

## Log in

Open http://localhost:8080. Without login you are sent to the login page (`/login`). Log in as `toke@loenbro.dk` with the password, or create a new user with "Create user" on the login page and log in as that user. The predefined user is the admin and can reset a created user's password on `/admin/users`. A new athlete starts without a running profile; set LT, weekly distance and available days in Profile and a goal in Goals, and the engine builds the training plan. The athlete stays logged in for a year with the cookie `remember-me` (HttpOnly), also after restarting the browser and the app.

The web app:

| Route | View |
|---|---|
| `#/` | Today (the "Today" tab) |
| `#/week/<n>` | Week (the "Plan" tab); the most recently shown week is remembered on the device |
| `#/workout/<week>/<day>` | Workout with the button "Mark as completed" / "✓ Completed". "Mark as completed" opens a dialog with the Garmin list (the athlete's runs from Garmin Connect from the last 7 days that have not been chosen, newest first); a row executes CMD-03, and "Complete without a Garmin activity" executes CMD-01. Without a connection, with an expired key or when Garmin rejects the key, the list shows "Connect Garmin again" with a button to Athlete settings. After completion, VIEW-04 (Garmin), VIEW-05 (enter Duration and Distance) or VIEW-06 is shown |
| `#/profile` | Athlete running profile (the "Profile" tab): LT, max HR, weekly distance, available days and the zones. Save executes only the commands for the changed data and shows in a dialog what is being saved. The button "Athlete settings: Garmin Connect" opens `#/settings` |
| `#/settings` | Feature-008 VIEW-01 "Athlete Settings" (under the Profile tab): whether Garmin Connect is connected, the key's expiry date, and why Garmin rejected the latest key. The athlete enters the Personal API key and the expiry date; Save executes CMD-02 and afterwards shows the stored Events. The key is never shown again |
| `#/goals` | Goals (the "Goals" tab): primary goal (distance, date, target time), test races and the plan. Dates that break the rules are shown with the reason before the athlete saves. Save executes only the commands for the changed data, including "Remove primary goal", and finally says that the training plan is being calculated. Below the form is the section "Race results" with the races that have been run and the buttons to VIEW-01 and VIEW-02 (Feature-007) |
| `#/race-result` | Feature-007 VIEW-01 "Race result" (under the Goals tab): the athlete chooses a test race or the primary goal that has been run and has no result, and enters finishing time and average HR. Save executes CMD-01, and the athlete is sent to `#/lt-proposal` when the proposal has been calculated. Recorded results are listed below |
| `#/lt-proposal` | Feature-007 VIEW-02 "LT proposal": current and proposed LT HR and LT pace, the change, the race, how the zones change, and the completed threshold workouts from the last 4 weeks. The buttons "Approve LT" (CMD-03) and "Reject LT" (CMD-04) |

Today (`#/`) shows a message with the button "Record race result" from the day after a test race or the primary goal until the result has been recorded, and a message when an LT proposal is waiting (Feature-007).

`?date=YYYY-MM-DD` replaces today's date, e.g. http://localhost:8080/?date=2026-11-03#/.

## API

All endpoints require login (cookie). Without login, `/api/…` answers `401`. `day` is the weekday from 0 (Monday) to 6 (Sunday), and `week` counts from 1. Through Caddy, `/api/coach/…` goes to Coach, `/api/current-user` to Administration and the rest to Athlete.

| Method | Path | Model |
|---|---|---|
| GET | `/api/training-plan?date=YYYY-MM-DD` | The current training plan for VIEW-01/VIEW-03 (the one that most recently got EVT-02). Before it is shown, Feature-003 SVC-01 reacts to the stimuli that have arrived since the athlete's training plan was last calculated, with `date` as today's date (B6) |
| GET | `/api/training-plans/{trainingPlan}?date=YYYY-MM-DD` | A specific training plan |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/mark-workout-completed` | CMD-01 → EVT-02 |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/complete-with-garmin-activity?date=YYYY-MM-DD` | CMD-03 → EXT-01 → AGG-03 → EVT-04; body `{"garminActivityId": 123}` |
| GET | `/api/garmin-activities?date=YYYY-MM-DD` | The Garmin list for VIEW-01: `status` (`ACTIVITIES`, `CONNECT_GARMIN_AGAIN` or `UNAVAILABLE`), `from`, `to` and `activities` (`garminActivityId`, `start` in local time, `name`, `activityType`, `distance` in km, `duration` in seconds and `averagePace` in seconds per km) |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/undo-workout-completion` | CMD-02 → EVT-03 (also removes the Completed activity, so a Garmin activity can be chosen again) |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/set-completed-activity-details` | CMD-04 → EVT-05; body `{"duration": <seconds>, "distance": <km>}` | Optional `effort` (1–10) and `feel` (0, 25, 50, 75 or 100).
| GET | `/api/athlete-running-profile` | Feature-002 VIEW-01: LT, max HR, weekly distance, available days, zones and HR zones Z1–Z5 |
| POST | `/api/athlete-running-profile/set-lt-hr-and-lt-pace` | Feature-002 CMD-01 → EVT-02 → SVC-01 → CMD-04 → EVT-05; body `{"ltHr": 169, "ltPace": <seconds per km>, "maxHr": 189}` or `{"ltUnknown": true}` |
| POST | `/api/athlete-running-profile/set-current-weekly-distance` | Feature-002 CMD-02 → EVT-03; body `{"weeklyDistance": <km>}` |
| POST | `/api/athlete-running-profile/set-available-days` | Feature-002 CMD-03 → EVT-04; body `{"days": [{"day": "TUESDAY", "focus": "SPEED", "secondarySession": false}, …]}` |
| GET | `/privacy` | Feature-013 VIEW-01 "Privacy policy" (HTML, no login) |
| GET | `/api/statistics?date=YYYY-MM-DD` | Feature-011 VIEW-01: `compliance`, `weeks` (planned and run km, Garmin and estimated load) and `trainingLoad` (last 7 days, average per 7 days of the last 28, `warning`); 204 without a training plan |
| GET | `/api/goals` | Feature-006 VIEW-01: `primaryGoal` (distance, `distanceInKm`, date, week, `targetTime` and `predictedTime` in seconds), `planStart`, `planStartSaved`, `planWeeks`, `testRaces` (distance, date, week and `daysToNext`: days to the next test race or to the goal), `ltPace` and `predictedTimes` for One mile, 5 km, 10 km and Half marathon |
| POST | `/api/goals/set-primary-goal` | Feature-006 CMD-01 → EVT-02; body `{"distance": "FIVE_KM", "date": "2027-01-23", "targetTime": <seconds>}` or `{"distance": "DISTANCE_IN_KM", "distanceInKm": 7.5, "date": …}`. `targetTime` is optional |
| POST | `/api/goals/plan-test-races` | Feature-006 CMD-02 → EVT-03; body `{"testRaces": [{"distance": "ONE_MILE", "date": "2026-11-03"}, …]}` with all test races (an empty list removes them) |
| POST | `/api/goals/set-plan-start` | Feature-006 CMD-05 → EVT-06; body `{"planStart": "2026-11-16"}` (a Monday on or after today) |
| POST | `/api/goals/remove-primary-goal` | Feature-006 CMD-03 → EVT-04 → SVC-01 → CMD-04 → EVT-05 ("Run longer"); no body |
| GET | `/api/race-results?date=YYYY-MM-DD` | Feature-007 VIEW-01: `today`, `races` (the test races and the primary goal with a date on or before `date`, in date order: `kind` (`TEST_RACE`/`PRIMARY_GOAL`), distance, `distanceInKm`, date, `providesLtHr`, `recorded`, `finishingTime` in seconds and `averageHr`) and `ltProposalPending` |
| POST | `/api/race-results/record-race-result?date=YYYY-MM-DD` | Feature-007 CMD-01 → EVT-01 → SVC-01 → CMD-02 → EVT-02; body `{"distance": "FIVE_KM", "date": "2027-01-23", "finishingTime": 1275, "averageHr": 172}`. `averageHr` is optional |
| GET | `/api/lt-proposal?date=YYYY-MM-DD` | Feature-007 VIEW-02: `current` (LT HR, LT pace, max HR), `proposal` (null without a proposal; otherwise `race` with the result, `proposedLtHr` (null = unchanged), `proposedLtPace`, `ltHr`/`ltPace` after approval, `ltHrChange`, `ltPaceChange`, `zones` now and after approval, and `problem` when the zones cannot be calculated), `thresholdActivitiesFrom` and `thresholdActivities` (completed threshold workouts in the last 4 weeks up to and including `date`) |
| POST | `/api/lt-proposal/approve-lt` | Feature-007 CMD-03 → EVT-03 → Feature-002 EVT-07 → Feature-002 SVC-01 → CMD-04 → EVT-05; no body |
| POST | `/api/lt-proposal/reject-lt` | Feature-007 CMD-04 → EVT-04; no body |
| GET | `/api/athlete-settings?date=YYYY-MM-DD` | Feature-008 VIEW-01: `garminConnect` with `connected`, `expiry`, `connectedAt`, `expired` (the expiry date has passed), `failure` and `failedAt` (Garmin rejected the latest key) and `checking`. The key is never included |
| GET | `/api/coach/settings` | Feature-015 VIEW-01 (Coach): `aiFeedback` and `aiApiKeySet`. The key is never included |
| POST | `/api/coach/settings` | Feature-015 CMD-01 → EVT-01 (Coach); body `{"aiFeedback": true, "aiApiKey": "…"}` (the key only when a new one is entered); `204` or `400` with the reason in `detail` |
| POST | `/api/training-plans/{trainingPlan}/workouts/{workout}/complete-with-activity-file` | Feature-004 CMD-05 → EVT-06; multipart with the FIT or TCX file in `file` (≤ 10 MB) and the optional `effort` and `feel`; `400` when the file cannot be used, `409` when the run already completed a workout |
| GET/POST | `/api/health-data-consent` | Feature-016 VIEW-01 / CMD-01; body `{"consent": true}` |
| GET/POST | `/api/coach/admin/ai-settings` | Feature-017 VIEW-01 / CMD-01 (admin only, else `403`); body `{"aiApiKey": "…"}`; the key is never returned |
| POST | `/api/coach/feedback/{trainingPlan}/{workout}` | Feature-012 CMD-01 → EVT-03 → CMD-02/CMD-03 → EVT-04/EVT-05 (Coach); answers the written feedback |
| POST | `/api/athlete-settings/set-garmin-connect-api-key?date=YYYY-MM-DD` | Feature-008 CMD-02 → EVT-02 → SVC-02 → CMD-01 → EXT-01 → EVT-01 → SVC-03 → CMD-03 → EVT-04, or EVT-03; body `{"apiKey": "<the key>", "expiry": "2027-01-30"}` |

The GET response has weeks with days, workouts (with `id`, `completed`, `completedActivity` (AGG-04) and `garminActivity` (AGG-03)), the week's key figures (`runningTime` in minutes without recovery runs, `recoveryRuns`, `completed`/`workouts`, `previousWeek`/`nextWeek`) and `today`: what the Today filter shows on the date (`WORKOUT`, `REST`, `BEFORE_START` or `COMPLETED`), and `currentWeek`. Activity steps with pace as the target have `paceRange` (the pace range). Without `date`, the server's date is used.

Feature-002's commands answer `204 No Content` or `400` with the reason in English in `detail`, e.g. when Speed and Threshold/tempo are on consecutive days.

Feature-006's commands also answer `204 No Content` or `400` with the reason in `detail`, e.g. "The plan is shorter than 4 weeks: …" or "The test race 10 km on Sunday 3 January 2027 is only 20 days before the primary goal …". The distances are `ONE_MILE`, `FIVE_KM`, `TEN_KM`, `HALF_MARATHON` and `DISTANCE_IN_KM` (only the primary goal); `RUN_LONGER` is set only by SVC-01. If two commands write to the same Goal at the same time, one of them answers `409 Conflict`.

Feature-007's commands also answer `204 No Content` or `400` with the reason in `detail`, e.g. "The test race 5 km on Saturday 23 January 2027 has not been run yet.", "A result has already been recorded for …" or "There is no LT proposal to approve.". `date` on Feature-007's endpoints is the athlete's today's date, as in the training plan (the web app sends it, also with `?date=`); without `date`, the server's date is used.

Feature-004's commands answer `204 No Content`. CMD-01 for a workout that is already completed, and CMD-02 for a workout that is not, store nothing. CMD-04 answers `409 Conflict` if the workout is not completed or already has a Completed activity (also from Garmin), and `400` if Duration or Distance is missing or not greater than 0. CMD-03 answers `409` with the reason in `detail` when the workout is already completed or when the Garmin activity has already been chosen; `409` with `code` = `CONNECT_GARMIN_AGAIN` when Garmin Connect is not connected, the key has expired, or Garmin rejects it; `400` when the activity is not a run from the last 7 days or Garmin does not know it; and `503` when Garmin Connect cannot be reached.

Feature-008's CMD-02 answers `204` when EVT-02 has been stored and Garmin has answered; GET `/api/athlete-settings` then shows whether the key was connected. If the key or the expiry date is missing, the key is not visible characters without spaces, or the expiry date has passed, it answers `400` with the reason in `detail`, and nothing is stored. An unknown training plan or workout gives `404`. If two commands write to the same workout at the same time, one of them answers `409 Conflict`.

POST requires the CSRF token: the web app reads the cookie `XSRF-TOKEN` and sends it in the header `X-XSRF-TOKEN`. The login form instead sends the hidden field `_csrf`. With curl you therefore first have to fetch the login page (it sets the cookie `XSRF-TOKEN`) and then send the same value in the header:

```powershell
curl.exe -s -c jar.txt -b jar.txt -o NUL http://localhost:8080/login
# The value of XSRF-TOKEN is in jar.txt
curl.exe -c jar.txt -b jar.txt -H "X-XSRF-TOKEN: <the value>" -d "username=toke@loenbro.dk" --data-urlencode "password=<password>" http://localhost:8080/login
```

It is easiest to use the web app.

## Run the tests

Docker Desktop must be running. Testcontainers starts `postgres:17` itself, and the tests create a random password, a random key and a random encryption key for Garmin while they run. Garmin Connect is a fake Garmin in the test (`FakeGarminConnect`, the JDK's HttpServer on 127.0.0.1); the tests never call the real Garmin.

```powershell
.\gradlew.bat test
```

If the project is in OneDrive, OneDrive can lock files in `build/`, so Gradle fails with "Unable to delete directory". Move the build folder outside OneDrive with the environment variable `RUNNINGCOACH_BUILD_DIR`:

```powershell
$env:RUNNINGCOACH_BUILD_DIR = "$env:USERPROFILE\tools\build\running-coach"
```

The tests are named after the Gherkin scenarios and mention the element IDs, e.g. `The athlete undoes a completion - CMD-02 records EVT-03 after EVT-02` and `A race week - Week 12 is a race week, and the running time does not include the 5 km test`. The Garmin scenarios (US-02 and "Undo makes the Garmin activity available again") each use their own key and Garmin account at the fake Garmin and their own Garmin activity ID (the scenarios' "run 123"). Feature-008 has no Gherkin scenarios; the tests follow the rules in section 7. The scenario "Plan shows the week the athlete looked at last" is UI state on the device and has no server test. Feature-006's scenarios have fixed dates (e.g. CMD-01 on Wednesday 28 October 2026 gives Plan start Monday 2 November 2026); they use their own athletes and get today's date as a parameter, while the API tests use dates based on the predefined athlete's Plan start. Feature-007's scenarios do the same (e.g. `The athlete records a 5 km test - CMD-01 with 5 km in 21-15 records EVT-01`). Feature-003's tests give each athlete a running profile, a goal and SVC-01 today's date as a parameter; the rules in Plan-rules.md are tested without a database in `PlanRulesTest`, among other things with 500 random plans. Feature-004's view tests read a training plan that the engine has built (`TestTrainingPlans.built`).

## Structure

```
src/main/kotlin/dk/nextstep/runningcoach/
  eventstore/                          event store: append and read streams, 409 on concurrent writes
  garminconnect/                       EXT-01 "Garmin Connect": the anti-corruption layer (the interface GarminConnect and HttpGarminConnect)
  athleteprofile/Vdot.kt               the VDOT formula from Feature-007 (CMD-02), which Feature-006 also uses for the predicted time (B12)
  athleteprofile/managerunningprofile/ Feature-002: CMD-01–CMD-04, SVC-01, the zone calculation and VIEW-01; the fold of Athlete also reads Feature-007's EVT-02–EVT-04
  athleteprofile/managegoals/          Feature-006: AGG-01–AGG-04 Goal, CMD-01–CMD-05, SVC-01 "Set default goal" and VIEW-01
  athleteprofile/approveltafterrace/   Feature-007: AGG-01 Race, CMD-01–CMD-04, SVC-01 "LT estimator", VIEW-01 "Race result" and VIEW-02 "LT proposal"
  athleteprofile/manageappsettings/  Feature-008: AGG-02/AGG-03 Athlete Settings, CMD-01–CMD-03, SVC-02/SVC-03 "Garmin Connect Service", the encrypted key and VIEW-01 "Athlete Settings"; CoachFeedbackSettings.kt is Feature-015 in Coach (the coach feedback setting and AI API keys)
  athleteprofile/createathlete/       Feature-014: SVC-01 "Create athlete"
  trainingplan/calculatetrainingplan/  Feature-003: AGG-03 Training plan, AGG-02 Workout, EVT-02, SVC-01 "Training plan engine" (TrainingPlanEngine), CMD-01 (CalculateWorkouts and WorkoutZones) and CMD-02 (PlanBlocksAndWeeks)
  trainingplan/completeworkout/        Feature-004: CMD-01–CMD-04, EVT-02–EVT-05, AGG-03/AGG-04, the Garmin list and the read side for VIEW-01/VIEW-03
  trainingplan/viewathletestatistics/ Feature-011: VIEW-01 "Statistics" (plan compliance, km per week, training load)
  trainingplan/coachfeedback/        Feature-012: WorkoutAssessor (Feedback-rules.md), templates, ClaudeFeedbackAi (Anthropic Java SDK) and CoachService
  usermanagement/                      Feature-001, Feature-010 and Feature-013 (Administration): static login, Create user, login page, remember-me cookie, CSRF, admin pages and the privacy policy
  platform/                            the three apps: the profiles, the shared login (SharedLogin.kt) and the event river (River.kt)
src/main/resources/
  db/migration/                        Flyway migrations (V1__events.sql, V2__garmin_connect_keys.sql, V3__ai_api_keys.sql, V4__river_outbox.sql)
  pages/login.html                     the login page
  static/                              the web app: index.html, app.js, app.css (the design system's CSS), icons and manifest
src/test/kotlin/…                      integration tests against Postgres in Testcontainers and a fake Garmin (garminconnect/FakeGarminConnect.kt)
```

The packages follow the use cases (the bounded contexts are now User Management, Athlete Profile, Training and Coaching; the package names are from before the split), and the code mentions the element IDs, so it can be traced back to the model.

## Architecture: three apps

| App | Profile | Owns (sends to the river) | Receives | Database |
|---|---|---|---|---|
| Administration | `administration` | `user` | – | `nextstep_admin` |
| Athlete | `athlete` | `athlete`, `athlete-profile`, `goal`, `race`, `athlete-settings`, `workout` | `user`, `training-plan`, `coach-feedback` | `nextstep_athlete` |
| Coach | `coach` | `training-plan`, `coach-feedback`, `coach-settings` | `user`, `athlete`, `athlete-profile`, `goal`, `workout` | `nextstep_coach` |

- **Commands and queries** are a REST API per app. Caddy (`docker/Caddyfile`) gives one address and routes by path.
- **Shared login:** Administration owns the login (session and remember-me cookie). For every other request Caddy asks Administration (`forward_auth` to `/auth/check`) and sends the user on in `X-NextStep-User` and `X-NextStep-Roles`; it removes those headers from the browser's request first. Athlete and Coach trust the headers (`TrustedHeaderSecurityConfig`), have no session of their own and are reachable only inside the Docker network. CSRF is the same double-submit cookie in all three.
- **Event river:** RabbitMQ with the topic exchange `nextstep.events` and the routing key `<category>.<type>` (e.g. `goal.PrimaryGoalSet`). Each app sends its own Events through an outbox (`RiverPublisher`, the table `river_outbox`: it reads the event store in order and waits for RabbitMQ's confirm), so nothing is lost when RabbitMQ or the app restarts. Each app has a durable queue `<app>.events`, where Events wait while the app is stopped or being updated. `RiverConsumer` stores received Events as copies with their stream and version (`appendReplica`, a copy it already has is skipped), and the app reacts to copies like to its own (`EventsAppended`). A message that cannot be read is logged and dropped; a database error puts it back in the queue.
- **Reactions across apps:** Athlete creates the athlete when a user is created (Feature-014). Coach recalculates the training plan when a goal or the running profile changes (Feature-003) and gives feedback when a workout gets a completed activity (Feature-012).
- The settings are `runningcoach.river.*` (`RUNNINGCOACH_RIVER_ENABLED`, `_APP`, `_PUBLISH`, `_CONSUME`); without them the river is off.

### Event store

The table `events` has `position` (global order), `stream_id`, `version`, `type`, `data` (jsonb) and `recorded_at`. The unique key on (`stream_id`, `version`) gives optimistic concurrency, and a trigger rejects `UPDATE` and `DELETE`.

| Stream | Events |
|---|---|
| `training-plan:<id>` | `TrainingPlanUpdated` (Feature-003 EVT-02) with the whole training plan (including Primary goal), all workouts with ID and the steps' zone, and `athlete`: the username of the athlete the plan belongs to. Plans from before version 31 (e.g. the formerly imported 5k-2026) are not used |
| `workout:<workout-ID>` | `WorkoutCompleted` (EVT-02), `WorkoutCompletedWithGarminActivity` (EVT-04) with AGG-03 Completed activity from Garmin in `completedActivity` (among others `garminActivityId`, which marks the activity as chosen), `WorkoutCompletedManually` (EVT-05) and `WorkoutCompletionUndone` (EVT-03). AGG-03 and AGG-04 are the same concept, Completed activity, and are in the workout's stream, so CMD-02 removes them. Owned by Athlete |
| `coach-feedback:<workout-ID>` | Feature-012 (Coach): `WorkoutAssessed` (EVT-03) and `CoachFeedbackWritten` (EVT-04/EVT-05) with `completionVersion`, the version of the workout's stream it assesses. A workout shows the latest feedback written since it was last completed |
| `coach-settings:<username>` | Feature-015 (Coach): `CoachFeedbackSet` (EVT-01) with `aiFeedback` and `aiKey` (id of the encrypted key) |
| `user:<username>` / `athlete:<username>` | Feature-001 `UserCreated` and Feature-010 `PasswordReset` (Administration; the river empties `passwordHash`), Feature-014 `AthleteCreated` (Athlete) |
| `athlete-profile:<username>` | Feature-002: `LtUpdated` (EVT-02), `WeeklyDistanceSet` (EVT-03), `AvailableDaysSet` (EVT-04) and `AthleteZonesCalculated` (EVT-05). Feature-007: `LtProposed` (EVT-02) with Proposed LT HR, Proposed LT Pace and the race, `LtApproved` (EVT-03, Feature-002's stimulus EVT-07) with the new LT HR and LT pace, and `LtRejected` (EVT-04). Feature-002's AGG-01 to AGG-04 and Feature-007's AGG-02 and AGG-03 are the same concept, Athlete, and share a stream. The athlete's current LT is the latest `LtUpdated` or `LtApproved` (max HR is kept) |
| `race:<username>` | Feature-007: `RaceResultRecorded` (EVT-01, AGG-01 Race: distance, `distanceInKm`, date, finishing time and average HR). Race is its own concept and has its own stream |
| `athlete-settings:<username>` | Feature-008: `GarminConnectApiKeyUpdated` (EVT-02) with `key` (id of the encrypted key, never the key itself) and `expiry`, `GarminConnected` (EVT-01), `GarminConnectionFailed` (EVT-03) with the reason, and `GarminConnectAccountConnected` (EVT-04, AGG-03: Key, Expiry and Connected). AGG-02 and AGG-03 are the same concept, Athlete Settings |
| `goal:<username>` | Feature-006: `PrimaryGoalSet` (EVT-02 and EVT-05, the same concept) with distance, date, Plan start and target time, `TestRacesPlanned` (EVT-03) with all test races, `PrimaryGoalRemoved` (EVT-04) and `PlanStartSet` (EVT-06) with Plan start. AGG-01 to AGG-04 are the same concept, Goal, and share a stream |

The table `garmin_connect_keys` (V2__garmin_connect_keys.sql) holds the athlete's Garmin Connect API keys: `id`, `username`, `encrypted` (AES-256-GCM with `RUNNINGCOACH_GARMIN_ENCRYPTION_KEY`, 12-byte nonce + ciphertext and tag, id and username as associated data) and `created_at`. The key is not in an event, not even encrypted, because the event store is append-only and a rejected key must be discarded: SVC-02 deletes the row before EVT-03 is stored, and SVC-03 deletes a previously connected key when a new one is connected.

### Garmin Connect (EXT-01)

`garminconnect/` is the anti-corruption layer that the description of SVC-02/SVC-03 mentions: the interface `GarminConnect` with the domain types `GarminActivity` and `GarminInterval` and the HTTP implementation `HttpGarminConnect`. Garmin's JSON, paths and error codes do not get further into the app. The key is exchanged for an access token (`POST /personalapitoken-service/personal-api/personal-api-key/token` with `Authorization: ApiKey <the key>`); the token is valid for 24 hours, cannot be renewed and is kept only in memory. The key and the token never appear in a log, an error message, an event or an API response.

| Call | Used for | Source |
|---|---|---|
| `POST /personalapitoken-service/personal-api/personal-api-key/token` | The key → access token (the response is the token as text, a JWT with `exp`) | Garmin's documentation and official Python client |
| `GET /userprofile-service/userprofile/settings` | Feature-008 CMD-01 "Get userprofile/settings" | Garmin's official Python client (github.com/garmin/connect-personal-api-python) |
| `GET /activitylist-service/activities/search/activities?start&limit&startDate&endDate` | The Garmin list | Same |
| `GET /activity-service/activity/{id}` | CMD-03: the activity with `summaryDTO` and `splitSummaries` | Same (the path); the fields are not documented |
| `GET /activity-service/activity/{id}/workouts` | AGG-03's Workout name | Same (the path); the fields are not documented |

The fields in Garmin's responses are read according to Garmin Connect's known format (e.g. `activityType.typeKey`, `startTimeLocal`, `distance` in metres, `averageSpeed` in m/s, `directWorkoutRpe`, `directWorkoutFeel`, `directWorkoutComplianceScore`, `lactateThresholdBpm`, `lactateThresholdSpeed` and `splitSummaries` with `splitType` `INTERVAL_*`). They have not been verified against the real Personal API; a field that is missing becomes empty. 401/403 means that Garmin rejects the key; other errors, that Garmin cannot be reached.

### Feature-008 and Feature-004's Garmin part: choices the features do not state

The features are implemented as written. Where they do not say enough, the smallest solution has been chosen; the choices are proposals for the model:

- **If Garmin cannot be reached** when the key is checked, this also gives EVT-03 "Garmin connection failed", and the key is discarded (the model has only EVT-01 and EVT-03). VIEW-01 asks the athlete to enter it again later.
- **A new key** that Garmin rejects is discarded; a previously connected key is still used. A new key that Garmin accepts replaces the connected one, which is discarded.
- **The expiry date** is used: after it, the Garmin list shows "Connect Garmin again" without calling Garmin, and VIEW-01 shows that the key has expired. If Garmin rejects the key later (expired or deleted), no Event is stored; the list and CMD-03 show "Connect Garmin again".
- **If Garmin cannot be reached** from the Garmin list or CMD-03, the list says so, and CMD-03 answers 503; the athlete can complete without a Garmin activity (CMD-01).
- **"The last 7 days"** are today and the 6 days before, by the activity's local start time. CMD-03, like the list, only takes runs from those 7 days; a "run" is Garmin's type `running` and its subtypes (`…_running`, `…_run` or running as the parent type).
- **CMD-03** for a workout that is already completed is rejected (409); CMD-02 must undo the completion first. A Garmin activity is chosen as long as a workout has it as its Completed activity; a lock in the database prevents two concurrent CMD-03 from choosing the same one.
- **AGG-03's fields** from Garmin: Effort is the athlete's RPE 1–10 (Garmin stores 10–100), Feel 0–100 (shown as Very weak, Weak, Normal, Strong and Very strong), Compliance in percent, LT HR and LT pace from the activity if Garmin has them, and Intervals from Garmin's summary of the intervals (Warm-up, Run, Recovery, Rest and Cool-down; Garmin's run/walk detection is not intervals).
- **Input validation of CMD-02**: the key is visible ASCII characters without spaces (it is sent in an HTTP header) and at most 1024 characters; the expiry date is a date that has not passed.
- **Feature-007 VIEW-02** still shows only the entered Completed activity (AGG-04) for threshold workouts, not Garmin's.

### Feature-003: choices the feature does not state

The plans are built according to `../TrainingParadigme/Plan-rules.md`. The choices that the quality assurance led to (R-21, R-42, R-44, R-53, R-72 and K-03) are stated there.

### Feature-006: choices the feature does not state

The feature is implemented as written. Where it does not say enough, the smallest solution has been chosen; the choices are proposals for the model:

- **Plan start** is set by the first CMD-01 (the Monday after today's date; a Monday gives the following Monday) and is kept when the goal is replaced or removed. The athlete can change it with CMD-05 to a Monday on or after today (R-90a in Plan-rules: the weeks before the old Plan start are built, also the current week, and workouts before the new Plan start are left out). A new plan is not started when the goal's date has passed.
- **The plan's length in weeks** is the number of weeks from Plan start up to and including the week with the goal (5 km on Saturday 23 January 2027 from Monday 2 November 2026 gives 12 weeks). The rule of at least 4 weeks is counted in days (at least 28).
- **"Run longer"** has no race distance, so the rule about test races that are longer than the goal does not apply to it, and it has no predicted time or target time. The athlete cannot choose "Run longer" with CMD-01 and cannot change its date; a new goal with CMD-01 replaces it.
- **CMD-01 only checks** Plan start + 28 days and 28 days after the last test race (as the feature says). If a new goal moves a longer test race into the last 8 weeks, CMD-01 is not rejected; VIEW-01 shows the test race with the reason.
- **Date in the past**: there is no rule that the goal or test races must be after today.
- **The current LT pace** for the predicted time is the one the latest zones (Feature-002 EVT-05) were calculated from, otherwise the latest EVT-02 "LT updated".
- **Save** executes CMD-03 first and CMD-01 before CMD-02, unless the new goal is less than 28 days after a stored test race; then the test races are stored first.

### Feature-007: choices the feature does not state

The feature is implemented as written. Where it does not say enough, the smallest solution has been chosen; the choices are proposals for the model:

- **A race** is a test race or the primary goal in the athlete's Goal (Feature-006), identified by distance and date. "Run longer" has no race distance and is not a race. CMD-01 only takes a race that has been run (date on or before today) and that has no result; a result cannot be corrected.
- **VIEW-01 is shown** under the Goals tab (`#/race-result`), and Today shows a message from the day after the race until the result has been recorded. VIEW-01 shows races from the race day onwards.
- **LT HR** is proposed only from the distances 10 km and Half marathon; a primary goal with a distance in km gives only LT pace, even when it is 10 km. If the proposal has only LT pace, CMD-03 keeps the current LT HR (EVT-03 always has both LT HR and LT pace). Without a current LT HR, CMD-03 is rejected.
- **A new proposal** replaces a proposal that is waiting; CMD-03 and CMD-04 always apply to the latest.
- **CMD-03 is rejected** when the zones cannot be calculated from the new LT (e.g. LT HR above max HR), so EVT-03 is always followed by Feature-002 EVT-05. VIEW-02 shows the reason.
- **"The threshold activities of the last weeks"** are the completed workouts of type Threshold in the current training plan in the last 4 weeks, with the planned pace and HR and the Completed activity the athlete has entered (Feature-004 AGG-04). Completed activity from Garmin (AGG-03) is not shown here yet.
- **Input validation**: finishing time is whole seconds above 0, average HR a whole number above 0, and a finishing time so long that the VDOT formula does not give a pace is rejected.
- **The training plan** is recalculated from the next Monday after EVT-03: EVT-03 → Feature-002 EVT-05 → Feature-003 SVC-01 (stimulus EVT-08).

Completion belongs to the workout's ID and therefore survives a recalculation of the training plan. Completed activity (AGG-04) is in the workout's stream, so CMD-02 removes it together with the completion. Completions from the former version that were stored per training plan, week and day (`workout:<plan>:<week>:<day>`) are no longer used.

### The web app

After a Save in Profile and Goals and after "Approve LT", the web app fetches the training plan again (Feature-003 SVC-01 calculates it once, B6), so Today and Plan show the new plan; the dialogs in Profile and Goals say "The training plan is being calculated.".

`static/index.html`, `static/app.js` and `static/app.css` are the web app's screens, navigation and appearance (originally from the now-deleted design system in `WebApp/`) with a few additions at the bottom of the CSS (four tabs in the bottom menu, form fields, the dialog, Goals' test race rows and plan, and the Garmin list's rows). Goals uses the colour for Test race/Race (`--test`) for test races and the primary goal, and so do Race result and LT proposal (Feature-007); threshold workouts in LT proposal have the colour for Threshold. The Garmin list's rows have the colour for Long run, and a connected Garmin Connect in Athlete settings has the colour for completed. The texts are in English (Feature-004, B4), and so is the workouts' content, which the plan engine generates. There is no service worker: completion is stored on the server, and the app requires a connection.

## Coach feedback with AI (Feature-012)

The coach is a hybrid (Feedback-rules.md version 2): the rules measure the workout and propose a verdict (`WorkoutAssessor`, `PeriodAssessor` for the periods of an activity file and the running form), and the AI – ChatGPT through OpenAI's Responses API (`OpenAiFeedbackAi`) – is the coach that writes the feedback as structured output. Everything to and from the AI passes the anti-corruption layer `AiCoachAcl`: out only whitelisted data without name, email, birthdate (only an age group), GPS or free text, with local references (S2.3, P4); in the answer must follow the schema, refer only to steps and periods that exist and use only numbers from the input, without LT changes or diagnoses. An answer that fails, a missing consent, the limits (3 AI feedbacks per workout and 10 per day per athlete) or an AI error give feedback from templates with the reason. The model is `RUNNINGCOACH_OPENAI_MODEL` (default `gpt-5`), the key is the admin's (Feature-017) or `RUNNINGCOACH_OPENAI_API_KEY`. The tests use `FakeFeedbackAi`; they never call OpenAI. `runningcoach.coach-feedback.automatic=false` switches off the automatic feedback after a completion, and `runningcoach.training-plan.automatic=false` Coach's automatic recalculation of the training plan.

## Activity files (Feature-004 CMD-05)

`trainingplan/completeworkout/activityfile/` reads FIT (an own decoder, no SDK) and TCX (StAX, XXE safe) into a normalized activity and matches its periods to the planned steps: by the watch's workout steps, by laps that follow the steps, or by detecting work and recovery from pace (thresholds as named constants in `ActivityPeriods`, to be tuned on real files); an easy run is split into thirds. GPS positions, names, notes and serial numbers are never read into the model, and the file is not kept. A run from the Garmin list also gets periods when Garmin gives its original FIT file (`/download-service/files/activity/{id}`; not yet verified against the Personal API).
