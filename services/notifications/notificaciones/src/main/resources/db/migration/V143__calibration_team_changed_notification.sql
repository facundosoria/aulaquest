-- Migration: V143__calibration_team_changed_notification.sql
-- Description: Aviso "cambió el equipo de evaluación, conviene recalibrar" al docente titular cuando cambia el
-- segundo evaluador o el árbitro de un curso con calibración vigente (CALIBRATION_TEAM_CHANGED, de llm-service).
-- Reutiliza la idempotencia de V140 (calibration_outcome_processed_event): solo falta la categoría del tipo de
-- aviso, la misma COURSES.

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CALIBRATION_TEAM_CHANGED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-19T00:00:00Z', 0);
