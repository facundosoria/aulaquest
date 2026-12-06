-- PBI #2198: actividad evaluable de tipo cuestionario (QUIZ) con puntaje fijo.
--
-- Se reutiliza course_activity: la definicion del cuestionario (preguntas,
-- opciones y clave correcta) y la visibilidad viven en su columna settings
-- (JSONB). Solo se agregan las columnas que necesitan ser consultadas u
-- ordenadas fuera del documento JSON.

-- Posicion de la actividad dentro de su seccion. Una actividad nueva se agrega
-- al final del orden.
ALTER TABLE course_activity ADD COLUMN order_index INT NOT NULL DEFAULT 0;

-- Version del contenido evaluable (preguntas, opciones y claves). Se incrementa
-- cada vez que cambian las preguntas; el alumno la reenvia al entregar y el
-- backend rechaza la entrega si no coincide, sin consumir el intento, para no
-- corregir nunca contra una clave distinta a la presentada.
ALTER TABLE course_activity ADD COLUMN content_version INT NOT NULL DEFAULT 1;

CREATE INDEX IF NOT EXISTS idx_course_activity_section_order
    ON course_activity (course_section_id, order_index);

-- Entrega definitiva (intento unico) de un alumno sobre un cuestionario.
-- answers guarda la opcion elegida por pregunta; score y total_questions son
-- calculados exclusivamente por el backend (1 punto por acierto, 0 por error).
CREATE TABLE student_quiz_submission (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_activity_id UUID NOT NULL REFERENCES course_activity(id),
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    student_id UUID NOT NULL,
    quiz_version INT NOT NULL,
    answers JSONB NOT NULL DEFAULT '{}'::jsonb,
    score INT NOT NULL CHECK (score >= 0),
    total_questions INT NOT NULL CHECK (total_questions > 0),
    submitted_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CHECK (score <= total_questions)
);

-- Intento unico: la unicidad no es parcial sobre is_active, de modo que ni un
-- doble envio concurrente ni una baja logica permiten un segundo resultado.
CREATE UNIQUE INDEX uq_student_quiz_submission_student_activity
    ON student_quiz_submission (course_activity_id, student_id);

CREATE INDEX idx_student_quiz_submission_student
    ON student_quiz_submission (student_id);

-- Auditoria generica (misma estrategia que V2).
CREATE TABLE student_quiz_submission_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);

CREATE TRIGGER trg_student_quiz_submission_audit
    AFTER INSERT OR UPDATE OR DELETE ON student_quiz_submission
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();
