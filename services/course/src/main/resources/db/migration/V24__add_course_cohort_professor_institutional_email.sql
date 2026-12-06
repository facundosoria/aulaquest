ALTER TABLE course_cohort_professor
    ADD COLUMN institutional_email VARCHAR(150);

COMMENT ON COLUMN course_cohort_professor.institutional_email IS
    'Email institucional informado por users al asignar al profesor.';
