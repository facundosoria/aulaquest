-- HU-73, T-73.1 fix: baja lógica en daily_activity (RF-NFR-01) en PostgreSQL.
-- La tabla es append-only (DEC-005), pero debe soportar baja lógica
-- para cumplir el estándar del proyecto: nunca se borra físicamente.
-- Se reemplaza el unique simple por un índice parcial que solo aplica
-- a filas activas, así un día borrado se puede reactivar.
ALTER TABLE daily_activity DROP CONSTRAINT uq_daily_activity_student_day;
ALTER TABLE daily_activity ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
CREATE UNIQUE INDEX uq_daily_activity_student_day
    ON daily_activity (student_id, course_cohort_id, activity_day)
    WHERE deleted_at IS NULL;
