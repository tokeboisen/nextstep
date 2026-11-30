#!/usr/bin/env python3
"""
Moves the data from the old shared database (runningcoach) into the three apps' databases: nextstep_admin,
nextstep_athlete and nextstep_coach (README.md, "Architecture: three apps"). The old database is not changed and is the
backup.

It must run before the three apps start for the first time: Athlete seeds a running profile into an empty database.
deploy.sh runs it with --if-needed on every deploy; locally it is run by hand once:

    docker compose -p runningcoach --profile app build
    python3 deploy/migrate-to-three-apps.py
    docker compose -p runningcoach --profile app up -d

What it does:
- Stops the old single app (--stop, the container name), so nothing more is written to the old database.
- Creates the three databases and their tables with the Flyway migrations from the app's own image (NEXTSTEP_IMAGE),
  run by the image flyway/flyway on the compose network (NEXTSTEP_NETWORK).
- Copies to each database the streams the app owns and copies of those it receives from the river (compose files). On
  the way WorkoutAssessed and CoachFeedbackWritten move from workout:<id> to Coach's stream coach-feedback:<id>, and
  CoachFeedbackWritten gets completionVersion: the version of the completion the feedback was given on. CoachFeedbackSet
  moves from athlete-settings:<user> to coach-settings:<user>. passwordHash is emptied outside Administration, as the
  river does. Garmin keys go to Athlete; the athletes' AI keys are not copied. The outbox is set after the copied Events, so they are not
  sent again.
- Marks nextstep_admin as migrated (a comment on the database). --if-needed does nothing when the mark is there, and
  stops with an error when the databases exist without it (made another way: check them, drop them and run again).
- If something fails, the new databases are dropped again and the old app is started again, so the next run retries.

The script refuses to write to a database that already has Events. Data is never printed.
"""
import argparse
import csv
import io
import json
import os
import subprocess
import sys
import tempfile
import zipfile

CONTAINER = os.environ.get("NEXTSTEP_PG_CONTAINER", "runningcoach-postgres-1")
NETWORK = os.environ.get("NEXTSTEP_NETWORK", "runningcoach_default")
IMAGE = os.environ.get("NEXTSTEP_IMAGE", "nextstep-app")
DB_PASSWORD = os.environ.get("RUNNINGCOACH_DB_PASSWORD", "runningcoach")
FLYWAY = "flyway/flyway:11"
SOURCE = "runningcoach"
MARK = "NextStep: migrated from runningcoach"
COMPLETED = {"WorkoutCompleted", "WorkoutCompletedWithGarminActivity"}
FEEDBACK = {"WorkoutAssessed", "CoachFeedbackWritten"}

TARGETS = {
    "nextstep_admin": {"own": {"user"}, "copies": set()},
    "nextstep_athlete": {
        "own": {"athlete", "athlete-profile", "goal", "race", "athlete-settings", "workout"},
        "copies": {"user", "training-plan", "coach-feedback"},
    },
    "nextstep_coach": {
        "own": {"training-plan", "coach-feedback", "coach-settings"},
        "copies": {"user", "athlete", "athlete-profile", "goal", "workout"},
    },
}
# The athletes' own AI API keys are not copied: NextStep uses one key of its own (Feature-015 version 2).
KEYS = {"nextstep_athlete": ["garmin_connect_keys"]}


def run(*command, stdin=None, env=None):
    result = subprocess.run(list(command), input=stdin, capture_output=True, text=True, env=env)
    if result.returncode != 0:
        sys.exit(f"{command[0]} {command[1]} failed: {(result.stdout + result.stderr).strip()[-500:]}")
    return result.stdout


def psql(database, *args, stdin=None):
    return run("docker", "exec", "-i", CONTAINER, "psql", "-v", "ON_ERROR_STOP=1", "-qAt", "-U", "runningcoach",
               "-d", database, *args, stdin=stdin)


def existing_databases():
    return set(psql("postgres", "-c", "SELECT datname FROM pg_database").split())


def migrated():
    return psql("postgres", "-c", "SELECT shobj_description(oid, 'pg_database') FROM pg_database "
                                  "WHERE datname = 'nextstep_admin'").strip() == MARK


def migrations_from_image(folder):
    """The Flyway migrations in the app's jar (BOOT-INF/classes/db/migration), so they match the deployed version."""
    container = run("docker", "create", IMAGE).strip()
    try:
        jar = os.path.join(folder, "app.jar")
        run("docker", "cp", f"{container}:/app/app.jar", jar)
    finally:
        subprocess.run(["docker", "rm", container], capture_output=True)
    target = os.path.join(folder, "sql")
    os.makedirs(target)
    with zipfile.ZipFile(jar) as archive:
        for name in archive.namelist():
            if name.startswith("BOOT-INF/classes/db/migration/") and name.endswith(".sql"):
                with open(os.path.join(target, os.path.basename(name)), "wb") as out:
                    out.write(archive.read(name))
    return target


def create_schema(database, migrations):
    if database not in existing_databases():
        psql("postgres", "-c", f"CREATE DATABASE {database} OWNER runningcoach")
    # The migrations are copied into the container instead of mounted: Docker Desktop cannot mount every host folder.
    env = dict(os.environ, FLYWAY_PASSWORD=DB_PASSWORD)
    container = run("docker", "create", "--network", NETWORK, "-e", "FLYWAY_PASSWORD", FLYWAY,
                    f"-url=jdbc:postgresql://postgres:5432/{database}", "-user=runningcoach", "migrate", env=env).strip()
    try:
        run("docker", "cp", f"{migrations}/.", f"{container}:/flyway/sql")
        run("docker", "start", "-a", container)
    finally:
        subprocess.run(["docker", "rm", container], capture_output=True)


def category(stream_id):
    return stream_id.split(":", 1)[0]


def read_source():
    if SOURCE not in existing_databases() or not psql(SOURCE, "-c", "SELECT to_regclass('events')").strip():
        return []
    rows = psql(SOURCE, "-c", "SELECT json_agg(json_build_object('stream', stream_id, 'version', version, 'type', type, "
                              "'data', data, 'at', recorded_at) ORDER BY position) FROM events")
    return json.loads(rows or "null") or []


def split_streams(events):
    """The events in their new streams, in the original order, with new versions per stream."""
    moved, versions, completed_at = [], {}, {}
    for e in events:
        stream, data, kind = e["stream"], dict(e["data"]), e["type"]
        key = stream.split(":", 1)[1]
        if category(stream) == "workout" and kind in FEEDBACK:
            stream = f"coach-feedback:{key}"
            if kind == "CoachFeedbackWritten":
                data["completionVersion"] = completed_at.get(key, 0)
        elif category(stream) == "athlete-settings" and kind == "CoachFeedbackSet":
            stream = f"coach-settings:{key}"
        versions[stream] = versions.get(stream, 0) + 1
        if category(stream) == "workout" and kind in COMPLETED:
            completed_at[key] = versions[stream]
        moved.append({"stream": stream, "version": versions[stream], "type": kind, "data": data, "at": e["at"]})
    return moved


def copy_events(database, events, keep_hash):
    out = io.StringIO()
    writer = csv.writer(out)
    for e in events:
        data = dict(e["data"])
        if not keep_hash and "passwordHash" in data:
            data["passwordHash"] = ""
        writer.writerow([e["stream"], e["version"], e["type"], json.dumps(data, ensure_ascii=False), e["at"]])
    psql(database, "-c", "\\copy events (stream_id, version, type, data, recorded_at) FROM STDIN WITH (FORMAT csv)", stdin=out.getvalue())
    psql(database, "-c", "UPDATE river_outbox SET position = (SELECT coalesce(max(position), 0) FROM events) WHERE id = 1")


def copy_table(database, table):
    if not psql(SOURCE, "-c", f"SELECT to_regclass('{table}')").strip():
        return 0
    rows = psql(SOURCE, "-c", f"\\copy {table} TO STDOUT WITH (FORMAT csv)")
    psql(database, "-c", f"\\copy {table} FROM STDIN WITH (FORMAT csv)", stdin=rows)
    return rows.count("\n")


def main():
    parser = argparse.ArgumentParser(description="Move NextStep's data from runningcoach into the three apps' databases.")
    parser.add_argument("--if-needed", action="store_true", help="do nothing when the databases are already migrated")
    parser.add_argument("--stop", metavar="CONTAINER", help="the old single app's container, stopped before copying")
    args = parser.parse_args()

    present = existing_databases() & set(TARGETS)
    if args.if_needed and present:
        if migrated():
            return
        sys.exit(f"{', '.join(sorted(present))} exist but are not marked as migrated: a migration stopped half way, or the "
                 "databases were made another way. Check them, drop them and run the script again.")
    if args.stop:
        subprocess.run(["docker", "stop", args.stop], capture_output=True)
    try:
        migrate()
    except SystemExit:
        # Nothing half done is left: the new databases did not exist before, so they are dropped, and the old app runs
        # again until the next attempt.
        for database in existing_databases() & set(TARGETS):
            subprocess.run(["docker", "exec", CONTAINER, "dropdb", "-U", "runningcoach", "--force", database], capture_output=True)
        if args.stop:
            subprocess.run(["docker", "start", args.stop], capture_output=True)
        raise


def migrate():
    with tempfile.TemporaryDirectory() as folder:
        migrations = migrations_from_image(folder)
        for database in TARGETS:
            create_schema(database, migrations)
    for database in TARGETS:
        if psql(database, "-c", "SELECT count(*) FROM events").strip() != "0":
            sys.exit(f"{database} already has events; nothing has been copied.")
    events = split_streams(read_source())
    for database, target in TARGETS.items():
        chosen = [e for e in events if category(e["stream"]) in target["own"] | target["copies"]]
        copy_events(database, chosen, keep_hash=database == "nextstep_admin")
        keys = {table: copy_table(database, table) for table in KEYS.get(database, [])}
        print(f"{database}: {len(chosen)} events" + "".join(f", {n} rows in {t}" for t, n in keys.items()))
    psql("postgres", "-c", f"COMMENT ON DATABASE nextstep_admin IS '{MARK}'")


if __name__ == "__main__":
    main()
