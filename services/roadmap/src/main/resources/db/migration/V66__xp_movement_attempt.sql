-- Issue #312: conserva los datos del intento cerrado para una eventual rectificación.
-- SQL común a PostgreSQL y H2; los registros históricos conservan NULL.

ALTER TABLE xp_movement ADD COLUMN id_attempt UUID;
ALTER TABLE xp_movement ADD COLUMN result_revision INT;
ALTER TABLE xp_movement ADD COLUMN status VARCHAR(16);
ALTER TABLE xp_movement ADD COLUMN node_id UUID;
ALTER TABLE xp_movement ADD COLUMN attempt_number INT;

CREATE UNIQUE INDEX uq_xp_movement_attempt_revision ON xp_movement (id_attempt, result_revision);
