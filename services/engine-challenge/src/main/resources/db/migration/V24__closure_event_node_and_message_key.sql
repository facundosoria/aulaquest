-- Roadmap node the attempt was opened from, published as id_node in the
-- closure event. Nullable: attempts opened before this migration did not keep it.
ALTER TABLE attempt ADD COLUMN node_id UUID;

-- Kafka message key of each outbox row. Closure events are keyed by student so
-- the platform keeps them ordered per student. Nullable: older rows keep being
-- keyed by aggregate_id.
ALTER TABLE outbox_event ADD COLUMN message_key VARCHAR(64);
