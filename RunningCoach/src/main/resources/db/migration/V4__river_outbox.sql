-- Event river (RabbitMQ) mellem NextStep-appsene: hvor langt appen er nået med at sende sine egne events. Én række.
-- Events fra andre apps gemmes som kopier i events med samme stream, version og tidspunkt.
CREATE TABLE river_outbox (
    id       INT    PRIMARY KEY CHECK (id = 1),
    position BIGINT NOT NULL
);

INSERT INTO river_outbox (id, position) VALUES (1, 0);
