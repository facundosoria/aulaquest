-- V6__update_cohort_professor_roles.sql
-- Actualizacion de roles de profesores de cohorte a espanol y modificacion de check constraint

-- 1. Primero se elimina el constraint antiguo para permitir valores en espanol
ALTER TABLE course_cohort_professor DROP CONSTRAINT IF EXISTS course_cohort_professor_role_check;

-- 2. Se migran los datos existentes
UPDATE course_cohort_professor SET role = 'GESTOR' WHERE role = 'MANAGER';
UPDATE course_cohort_professor SET role = 'PROFESOR' WHERE role = 'PROFESSOR';
UPDATE course_cohort_professor SET role = 'PROFESOR_LECTURA' WHERE role = 'PROFESSOR_READ_ONLY';

-- 3. Se agrega el nuevo constraint con los roles en espanol
ALTER TABLE course_cohort_professor ADD CONSTRAINT course_cohort_professor_role_check
    CHECK (role IN ('GESTOR', 'PROFESOR', 'PROFESOR_LECTURA'));
