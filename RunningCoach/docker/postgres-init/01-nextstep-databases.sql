-- The databases of the three NextStep apps on the same Postgres server. Each app creates its own tables with Flyway.
-- The database runningcoach is used by ./gradlew bootRun (all three apps in one process).
CREATE DATABASE nextstep_admin OWNER runningcoach;
CREATE DATABASE nextstep_athlete OWNER runningcoach;
CREATE DATABASE nextstep_coach OWNER runningcoach;
