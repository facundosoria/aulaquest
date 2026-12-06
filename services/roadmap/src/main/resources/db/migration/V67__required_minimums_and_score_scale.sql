-- Extensión aditiva del contrato Motor/Roadmap. Sin backfill de comprobaciones históricas.
ALTER TABLE xp_movement ADD COLUMN required_minimums_met BOOLEAN;
ALTER TABLE xp_movement ADD COLUMN max_score INTEGER;
ALTER TABLE xp_movement ADD COLUMN target_experience BIGINT;
ALTER TABLE xp_movement ADD COLUMN previous_result_revision INTEGER;
ALTER TABLE xp_movement ADD COLUMN source_revision INTEGER;

-- La nota conserva la escala del Motor; los datos sin escala mantienen el rango legacy.
ALTER TABLE xp_movement DROP CONSTRAINT ck_xp_movement_score;
ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_score
    CHECK (score >= 0 AND score <= COALESCE(max_score, 100));
ALTER TABLE xp_movement ADD CONSTRAINT ck_xp_movement_max_score CHECK (max_score > 0);
