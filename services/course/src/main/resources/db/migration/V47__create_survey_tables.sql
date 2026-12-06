-- ============================================================================
-- V41: Tablas de Encuestas (Plantillas, Cohortes y Respuestas)
-- ============================================================================

-- 1. PLANTILLAS DE ENCUESTA (Gestionadas por el Administrador)
CREATE TABLE survey_template (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    is_system_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE UNIQUE INDEX uq_survey_template_default_active
    ON survey_template (is_system_default)
    WHERE is_system_default = TRUE AND is_active = TRUE;

-- 2. SECCIONES DE LA PLANTILLA
CREATE TABLE survey_template_section (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    template_id UUID NOT NULL REFERENCES survey_template(id) ON DELETE CASCADE,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    section_type VARCHAR(50) NOT NULL,
    order_index INT NOT NULL DEFAULT 0,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_survey_template_section_template ON survey_template_section (template_id, order_index);

-- 3. PREGUNTAS DE LA PLANTILLA
CREATE TABLE survey_template_question (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    section_id UUID NOT NULL REFERENCES survey_template_section(id) ON DELETE CASCADE,
    question_text TEXT NOT NULL,
    question_type VARCHAR(50) NOT NULL,
    is_required BOOLEAN NOT NULL DEFAULT TRUE,
    order_index INT NOT NULL DEFAULT 0,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_survey_template_question_section ON survey_template_question (section_id, order_index);

-- 4. VINCULO OPCIONAL DE PLANTILLA EN COHORTE
ALTER TABLE course_cohort ADD COLUMN survey_template_id UUID REFERENCES survey_template(id);

-- 5. INSTANCIA DE ENCUESTA PARA COHORTE ARCHIVADA
CREATE TABLE cohort_survey (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    survey_template_id UUID REFERENCES survey_template(id),
    title VARCHAR(200) NOT NULL,
    description TEXT,
    archived_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE UNIQUE INDEX uq_cohort_survey_active ON cohort_survey (course_cohort_id) WHERE is_active = TRUE;

-- 6. SECCIONES CONGELADAS DE LA COHORTE
CREATE TABLE cohort_survey_section (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    cohort_survey_id UUID NOT NULL REFERENCES cohort_survey(id) ON DELETE CASCADE,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    section_type VARCHAR(50) NOT NULL,
    order_index INT NOT NULL DEFAULT 0,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_cohort_survey_section_survey ON cohort_survey_section (cohort_survey_id, order_index);

-- 7. PREGUNTAS CONGELADAS DE LA COHORTE
CREATE TABLE cohort_survey_question (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    cohort_survey_section_id UUID NOT NULL REFERENCES cohort_survey_section(id) ON DELETE CASCADE,
    question_text TEXT NOT NULL,
    question_type VARCHAR(50) NOT NULL,
    is_required BOOLEAN NOT NULL DEFAULT TRUE,
    order_index INT NOT NULL DEFAULT 0,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_cohort_survey_question_section ON cohort_survey_question (cohort_survey_section_id, order_index);

-- 8. PADRON DE PARTICIPACION / CONTROL DE BLOQUEO
CREATE TABLE cohort_survey_participant (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    cohort_survey_id UUID NOT NULL REFERENCES cohort_survey(id) ON DELETE CASCADE,
    student_id UUID NOT NULL,
    completed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE UNIQUE INDEX uq_cohort_survey_participant_active 
    ON cohort_survey_participant (cohort_survey_id, student_id) 
    WHERE is_active = TRUE;

CREATE INDEX idx_cohort_survey_participant_student ON cohort_survey_participant (student_id);

-- 9. URNA ANONIMA DE ENTREGAS
CREATE TABLE cohort_survey_submission (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    cohort_survey_id UUID NOT NULL REFERENCES cohort_survey(id) ON DELETE CASCADE,
    submitted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_cohort_survey_submission_survey ON cohort_survey_submission (cohort_survey_id);

-- 10. RESPUESTAS ANONIMAS
CREATE TABLE cohort_survey_answer (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    submission_id UUID NOT NULL REFERENCES cohort_survey_submission(id) ON DELETE CASCADE,
    question_id UUID NOT NULL REFERENCES cohort_survey_question(id),
    target_professor_id UUID,
    selected_option VARCHAR(100),
    numeric_value INT,
    text_value TEXT,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_cohort_survey_answer_submission ON cohort_survey_answer (submission_id);
CREATE INDEX idx_cohort_survey_answer_question ON cohort_survey_answer (question_id);
CREATE INDEX idx_cohort_survey_answer_professor ON cohort_survey_answer (target_professor_id);

-- 11. AUDITORIA GENERICA (Estrategia estandar V2)
CREATE TABLE survey_template_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_survey_template_audit
    AFTER INSERT OR UPDATE OR DELETE ON survey_template
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE survey_template_section_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_survey_template_section_audit
    AFTER INSERT OR UPDATE OR DELETE ON survey_template_section
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE survey_template_question_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_survey_template_question_audit
    AFTER INSERT OR UPDATE OR DELETE ON survey_template_question
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_section_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_section_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey_section
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_question_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_question_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey_question
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_participant_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_participant_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey_participant
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_submission_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_submission_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey_submission
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TABLE cohort_survey_answer_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TRIGGER trg_cohort_survey_answer_audit
    AFTER INSERT OR UPDATE OR DELETE ON cohort_survey_answer
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();
