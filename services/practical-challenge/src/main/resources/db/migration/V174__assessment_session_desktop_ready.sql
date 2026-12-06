-- V174 instante en que la app de escritorio avisó que terminó de prepararse (imágenes y espacio
-- de trabajo) y está lista para clonar. Pertenece a la sesión: una vinculación nueva empieza sin
-- él. Con app.assessment.activation.require-desktop-ready, el Motor solo ve el escritorio
-- conectado (y Practical solo acepta la activación) cuando la sesión activa ya lo registró.

ALTER TABLE assessment_sessions ADD COLUMN IF NOT EXISTS desktop_ready_at timestamp(6) with time zone;
