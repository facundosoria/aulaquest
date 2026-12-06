-- HU-45, T-45.11 (CA5): el profesor elige por roadmap si el ranking ordena por
-- XP o por NOTAS (promedio de la mejor nota de cada desafío rendido).
-- SQL común a PostgreSQL y H2.

-- Nota del intento en el motor de desafíos (0 a 100). Null si no hubo corrección
-- o en intentos previos a V49 (sin backfill, D3).
ALTER TABLE xp_movement ADD COLUMN score INTEGER
    CONSTRAINT ck_xp_movement_score CHECK (score BETWEEN 0 AND 100);

-- Ajuste de orden del ranking del roadmap: XP por defecto (D5).
ALTER TABLE roadmap ADD COLUMN ranking_order VARCHAR(16) DEFAULT 'XP' NOT NULL
    CONSTRAINT ck_roadmap_ranking_order CHECK (ranking_order IN ('XP', 'SCORE'));
