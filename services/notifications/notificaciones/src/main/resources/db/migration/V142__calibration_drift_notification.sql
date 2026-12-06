-- Migration: V142__calibration_drift_notification.sql
-- Description: Aviso "conviene recalibrar" al docente titular cuando las correcciones recientes se alejan de las
-- notas de la IA (CALIBRATION_DRIFT_DETECTED, de llm-service). Reutiliza la idempotencia de V140
-- (calibration_outcome_processed_event): solo falta la categoría del tipo de aviso, la misma COURSES.

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CALIBRATION_DRIFT_DETECTED', 'COURSES', 'system', TIMESTAMPTZ '2026-11-18T00:00:00Z', 0);
