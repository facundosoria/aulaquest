-- Issue #476 (DEC-033 con Mercado): el XP que sale de un cofre de Mercado entra al
-- ledger como una fuente nueva, MARKET_CHEST, sin desafio, nodo ni intento.
-- Hasta ahora toda fila venia de un cierre del Motor y challenge_id era obligatorio.
--
-- Migracion aditiva sobre una tabla append-only: las filas existentes quedan como
-- CHALLENGE (el default) y ya cumplen los CHECK porque todas tienen challenge_id.
ALTER TABLE xp_movement
    ALTER COLUMN challenge_id DROP NOT NULL;

ALTER TABLE xp_movement
    ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT 'CHALLENGE';

-- order_id de Mercado. VARCHAR y no UUID: las ordenes viejas de Mercado usan un id
-- numerico, aunque una orden de cofre siempre lleva UUID.
ALTER TABLE xp_movement
    ADD COLUMN reference_id VARCHAR(36);

ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_source_type
    CHECK (source_type IN ('CHALLENGE', 'MARKET_CHEST'));

-- Forma de cada fuente. Un premio de cofre no pertenece a ningun roadmap ni intento:
-- si tuviera roadmap_id o nota entraria al promedio del ranking y a las consultas por nodo.
ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_source_shape
    CHECK ((source_type = 'CHALLENGE' AND challenge_id IS NOT NULL)
        OR (source_type = 'MARKET_CHEST' AND reference_id IS NOT NULL AND xp > 0
            AND challenge_id IS NULL AND section_id IS NULL AND roadmap_id IS NULL
            AND node_id IS NULL AND id_attempt IS NULL AND score IS NULL));

-- Una orden acredita una sola vez aunque Mercado la republique con otro event_id.
-- Unique comun y no parcial: PostgreSQL y H2 tratan los NULL como distintos, asi que
-- las filas CHALLENGE (reference_id NULL) no chocan entre si y no hace falta un
-- archivo por vendor.
ALTER TABLE xp_movement ADD CONSTRAINT uq_xp_movement_source_reference
    UNIQUE (organization_id, source_type, reference_id);
