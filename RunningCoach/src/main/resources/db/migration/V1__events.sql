-- Event store: append-only. Hver stream er ét aggregate, og version tæller op fra 1 i streamen.
-- Den unikke nøgle på (stream_id, version) giver optimistic concurrency: to samtidige appends
-- til samme version kan ikke begge lykkes.
CREATE TABLE events (
    position    BIGSERIAL   PRIMARY KEY,
    stream_id   TEXT        NOT NULL,
    version     BIGINT      NOT NULL,
    type        TEXT        NOT NULL,
    data        JSONB       NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT events_stream_id_version_key UNIQUE (stream_id, version)
);

-- Events ændres og slettes aldrig.
CREATE FUNCTION events_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'events er append-only: % er ikke tilladt', TG_OP;
END;
$$;

CREATE TRIGGER events_append_only
    BEFORE UPDATE OR DELETE ON events
    FOR EACH ROW EXECUTE FUNCTION events_append_only();
