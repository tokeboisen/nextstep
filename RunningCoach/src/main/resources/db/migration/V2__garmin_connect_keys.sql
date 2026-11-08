-- Feature-008 "Manage Garmin Connect Account": atletens Garmin Connect Personal API key, krypteret med AES-256-GCM
-- (nøglen i RUNNINGCOACH_GARMIN_ENCRYPTION_KEY). Nøglen ligger ikke i events: event store er append-only, men en nøgle,
-- Garmin afviser (EVT-03 "Garmin connection failed"), skal kasseres, og det kan kun en række, der kan slettes.
-- Eventsene henviser til nøglen med id.
CREATE TABLE garmin_connect_keys (
    id         UUID        PRIMARY KEY,
    username   TEXT        NOT NULL,
    -- 12 bytes nonce efterfulgt af ciphertext og GCM-tag.
    encrypted  BYTEA       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX garmin_connect_keys_username ON garmin_connect_keys (username);
