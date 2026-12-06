-- El email institucional llega en STUDENT_REGISTERED y solo se usaba para
-- buscar al alumno en el padron. Una solicitud pendiente se muestra al profesor
-- con el legajo y nada mas; con el email puede reconocer al alumno sin consultar
-- a users.

ALTER TABLE enrollment ADD COLUMN institutional_email VARCHAR(150);

COMMENT ON COLUMN enrollment.institutional_email IS
    'Email institucional informado por users al registrar al alumno. NULL si la matricula se creo por HTTP o antes de esta migracion.';
