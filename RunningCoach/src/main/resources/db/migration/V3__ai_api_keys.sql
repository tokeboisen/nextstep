-- Feature-008 "Manage app settings": atletens AI API-nøgle til coach-feedback med AI (Feature-012), krypteret med
-- AES-256-GCM som Garmin-nøglerne. Nøglen ligger ikke i events; EVT-05 "Coach feedback set" henviser til rækken med id.
CREATE TABLE ai_api_keys (
    id         UUID        PRIMARY KEY,
    username   TEXT        NOT NULL,
    -- 12 bytes nonce efterfulgt af ciphertext og GCM-tag.
    encrypted  BYTEA       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ai_api_keys_username ON ai_api_keys (username);
