-- HT-17, T-17.3 (DEC-017, P2): cada roadmap elige si su XP (y el nivel y el ranking
-- que salen de él) suma al curso o queda propio del roadmap. SQL común a PostgreSQL y H2.

-- Ámbito del XP del roadmap. COURSE por defecto: todo lo existente sigue sumando
-- al curso y nadie ve un cambio hasta que el profesor elija otro modo (HU-57).
ALTER TABLE roadmap ADD COLUMN progress_scope VARCHAR(16) DEFAULT 'COURSE' NOT NULL
    CONSTRAINT ck_roadmap_progress_scope CHECK (progress_scope IN ('COURSE', 'ROADMAP'));

-- Roadmap donde se ganó cada movimiento del ledger.
ALTER TABLE xp_movement ADD COLUMN roadmap_id UUID REFERENCES roadmap (id);

-- Foto del modo del roadmap al momento del evento: TRUE si el movimiento sumó a
-- student_course.total_xp (COURSE), FALSE si quedó como XP propio del roadmap
-- (ROADMAP). El XP propio de un roadmap suma solo sus movimientos en FALSE, así un
-- movimiento cuenta en un único ámbito y cambiar el modo rige hacia adelante, sin
-- reescribir nada (RF-CFG-06). Hasta V27 todo sumaba al curso: backfill TRUE.
ALTER TABLE xp_movement ADD COLUMN counted_in_course BOOLEAN DEFAULT TRUE NOT NULL;

-- Backfill desde la sección del movimiento (incluso si la sección se dio de baja).
UPDATE xp_movement
SET roadmap_id = (SELECT s.roadmap_id FROM section s WHERE s.id = xp_movement.section_id)
WHERE section_id IS NOT NULL;

-- Sin sección: el roadmap principal del curso. V27 garantiza a lo sumo uno.
UPDATE xp_movement
SET roadmap_id = (SELECT r.id FROM roadmap r
                  WHERE r.course_cohort_id = xp_movement.course_cohort_id AND r.is_primary)
WHERE roadmap_id IS NULL;

-- Queda nullable: un movimiento de un curso sin roadmap no tiene a cuál ir. Ninguna
-- consulta por roadmap lo cuenta, y el total del curso (total_xp) no cambia.
CREATE INDEX idx_xp_movement_roadmap_student ON xp_movement (roadmap_id, student_id);
