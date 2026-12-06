-- Da nombre explicito al unique de xp_movement.event_id para poder identificarlo
-- por getConstraintName() ante DataIntegrityViolationException (ALTA-2).
--
-- En PostgreSQL el constraint anonimo de V1 se llama xp_movimiento_event_id_key.
-- En H2 (modo PostgreSQL) se autogenera en mayusculas como CONSTRAINT_D2 o CONSTRAINT_INDEX_D.
-- Usamos IF EXISTS para que el drop funcione de manera idempotente en ambos motores.

ALTER TABLE xp_movement DROP CONSTRAINT IF EXISTS xp_movimiento_event_id_key;
ALTER TABLE xp_movement DROP CONSTRAINT IF EXISTS xp_movement_event_id_key;
ALTER TABLE xp_movement DROP CONSTRAINT IF EXISTS "CONSTRAINT_D2";
ALTER TABLE xp_movement DROP CONSTRAINT IF EXISTS "CONSTRAINT_INDEX_D";
ALTER TABLE xp_movement ADD CONSTRAINT uq_xp_movement_event_id UNIQUE (event_id);
