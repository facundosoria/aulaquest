-- Inbox transaccional para consumidores Kafka. La clave une el consumidor
-- lógico y el event_id del sobre: un redelivery no vuelve a ejecutar su efecto,
-- pero otro consumidor puede procesar el mismo evento.
CREATE TABLE processed_kafka_events (
    event_id UUID NOT NULL,
    consumer_name VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (consumer_name, event_id)
);

CREATE INDEX idx_processed_kafka_events_processed_at
    ON processed_kafka_events (processed_at);

CREATE INDEX idx_processed_kafka_events_event_id
    ON processed_kafka_events (event_id);
