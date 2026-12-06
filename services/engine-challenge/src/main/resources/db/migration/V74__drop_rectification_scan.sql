-- The completed-attempt rectification scan was removed; rectifications arrive only through the
-- producers' transactional outbox (Kafka).
DROP TABLE rectification_recovery_retry;
DROP TABLE rectification_recovery_state;
