-- HU-73, T-73.1 fix: baja lógica en daily_activity (RF-NFR-01) en H2.
-- La tabla es append-only (DEC-005), pero debe soportar baja lógica
-- para cumplir el estándar del proyecto: nunca se borra físicamente.
-- Se quita el unique simple y se emula la unicidad parcial con una
-- columna calculada active_day: vale activity_day cuando la fila está
-- activa y NULL cuando está borrada. El unique sobre esa columna
-- permite reactivar un día previamente borrado.
ALTER TABLE daily_activity DROP CONSTRAINT uq_daily_activity_student_day;
ALTER TABLE daily_activity ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE daily_activity
    ADD COLUMN active_day DATE AS CASE WHEN deleted_at IS NULL THEN activity_day END;
CREATE UNIQUE INDEX uq_daily_activity_active_day
    ON daily_activity (student_id, course_cohort_id, active_day);
