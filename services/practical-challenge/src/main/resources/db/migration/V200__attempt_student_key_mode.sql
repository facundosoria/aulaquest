-- V200 attempt student_key_mode: modo de clave propia del estudiante que el curso tenia habilitado cuando se abrio
-- el intento (SYSTEM_ONLY | STUDENT_THEN_SYSTEM | STUDENT_ONLY). Se congela al abrir y la aplicacion nunca lo actualiza.
-- Los intentos existentes y los que no consultan al servicio llm quedan en SYSTEM_ONLY: el comportamiento de siempre.

ALTER TABLE attempts ADD COLUMN student_key_mode varchar(24) NOT NULL DEFAULT 'SYSTEM_ONLY';
