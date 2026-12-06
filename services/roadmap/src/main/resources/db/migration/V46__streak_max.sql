-- HU-73, T-73.2: racha máxima guardada por alumno y cohorte.
-- La racha vigente se deriva de daily_activity (T-73.1); la máxima se
-- calcula sobre el historial y se guarda como caché al registrar actividad.
-- DEFAULT 0: las filas existentes arrancan sin máxima hasta superarla.
ALTER TABLE student_course ADD COLUMN max_streak INTEGER NOT NULL DEFAULT 0;
