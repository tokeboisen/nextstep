-- Feature-015 version 2: NextStep calls the AI with its own API key, so the athletes' own AI API keys are deleted.
DROP TABLE IF EXISTS ai_api_keys;

-- Feature-017 "Set AI API key": NextStep's own OpenAI API key, set by the admin, encrypted like the Garmin keys. One row.
CREATE TABLE ai_api_key (
    id        INT PRIMARY KEY CHECK (id = 1),
    encrypted BYTEA NOT NULL
);
