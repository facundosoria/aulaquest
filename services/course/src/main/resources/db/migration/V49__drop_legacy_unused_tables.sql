-- ============================================================================
-- V49: Limpieza de tablas, auditorias y columnas en desuso
-- ============================================================================
-- 1. Eliminacion de la tabla de entregas de cuestionarios locales (PBI #2198)
--    reemplazados por los microservicios de Desafios (Temas 03 y 04).
DROP TABLE IF EXISTS student_quiz_submission_audit CASCADE;
DROP TABLE IF EXISTS student_quiz_submission CASCADE;

-- 2. Eliminacion de tablas iniciales de asistencia (V1) que fueron superadas
--    por el modulo real de asistencia (V35: class_session y attendance_record).
DROP TABLE IF EXISTS attendance_audit CASCADE;
DROP TABLE IF EXISTS attendance CASCADE;
DROP TABLE IF EXISTS class_audit CASCADE;
DROP TABLE IF EXISTS class CASCADE;

-- 3. Eliminacion de tablas iniciales de restricciones de actividad (V1) que fueron
--    superadas por content_restriction_set y content_restriction_condition (V12).
DROP TABLE IF EXISTS activity_restriction_audit CASCADE;
DROP TABLE IF EXISTS activity_restriction CASCADE;

-- 4. Eliminacion de columna description en course_base (migrada a long_description en V18).
ALTER TABLE course_base DROP COLUMN IF EXISTS description;
