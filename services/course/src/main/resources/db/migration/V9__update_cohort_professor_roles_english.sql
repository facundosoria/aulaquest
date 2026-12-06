-- V9__update_cohort_professor_roles_english.sql
-- Actualizacion de roles de profesores de cohorte a ingles (manteniendo GESTOR) y actualizacion del check constraint

-- 1. Eliminar constraint previo
ALTER TABLE course_cohort_professor DROP CONSTRAINT IF EXISTS course_cohort_professor_role_check;

-- 2. Migrar datos existentes a ingles (con GESTOR)
UPDATE course_cohort_professor SET role = 'PROFESSOR' WHERE role = 'PROFESOR';
UPDATE course_cohort_professor SET role = 'PROFESSOR_READ_ONLY' WHERE role = 'PROFESOR_LECTURA';

-- 3. Agregar nuevo constraint con roles estandarizados
ALTER TABLE course_cohort_professor ADD CONSTRAINT course_cohort_professor_role_check
    CHECK (role IN ('GESTOR', 'PROFESSOR', 'PROFESSOR_READ_ONLY'));
