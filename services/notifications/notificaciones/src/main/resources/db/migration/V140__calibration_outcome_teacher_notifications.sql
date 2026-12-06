-- Migration: V140__calibration_outcome_teacher_notifications.sql
-- Description: Avisa al docente el resultado de la calibración de IA de su curso (CALIBRATION_APPROVED,
-- CALIBRATION_OUT_OF_TOLERANCE, CALIBRATION_RUN_FAILED, CALIBRATION_ACTIVATED y CALIBRATION_SUSPENDED).
-- 1) Idempotencia propia del consumidor: el processed_events compartido se indexa solo por event_id, así que
--    marcar aquí un evento de calibración impediría que otro grupo lo procese (mismo criterio que V122).
-- 2) Categoría de las notificaciones nuevas: se agrupan en COURSES, la categoría que ya usan los avisos de cursos.

CREATE TABLE calibration_outcome_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_calibration_outcome_processed_event_processed_at
    ON calibration_outcome_processed_event (processed_at);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CALIBRATION_APPROVED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-16T00:00:00Z', 0),
    ('CALIBRATION_OUT_OF_TOLERANCE', 'COURSES', 'system', TIMESTAMPTZ '2026-11-16T00:00:00Z', 0),
    ('CALIBRATION_RUN_FAILED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-16T00:00:00Z', 0),
    ('CALIBRATION_ACTIVATED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-16T00:00:00Z', 0),
    ('CALIBRATION_SUSPENDED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-16T00:00:00Z', 0);
