-- Integridad del ledger de XP: un cierre no puede registrar XP negativo ni un
-- XP objetivo negativo. Las rectificaciones (result_revision > 1) sí guardan
-- deltas compensatorios negativos por diseño append-only; el CHECK los admite
-- solo en esas revisiones y bloquea valores negativos en el cierre inicial y
-- en registros legacy (result_revision NULL).
ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_xp_non_negative
    CHECK (xp >= 0 OR (result_revision IS NOT NULL AND result_revision > 1));

ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_target_experience_non_negative
    CHECK (target_experience IS NULL OR target_experience >= 0);
