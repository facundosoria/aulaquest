
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE system_parameter (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    category VARCHAR(50) NOT NULL,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_system_parameter_category_code_active
    ON system_parameter (category, code) WHERE is_active = TRUE;

CREATE TABLE institution (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    address VARCHAR(300),
    contact_email VARCHAR(150),
    contact_phone VARCHAR(50),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_institution_name_active
    ON institution (name) WHERE is_active = TRUE;

INSERT INTO institution (name, is_active)
VALUES ('Universidad Tecnológica Nacional', TRUE);

CREATE TABLE course_base (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    institution_id UUID NOT NULL REFERENCES institution(id),
    name VARCHAR(200) NOT NULL,
    description TEXT,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_course_base_institution_id ON course_base (institution_id);

CREATE TABLE course_cohort (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_base_id UUID NOT NULL REFERENCES course_base(id),
    course_cohort_origin_id UUID REFERENCES course_cohort(id),
    invitation_code VARCHAR(50),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CHECK (end_date >= start_date)
);
CREATE INDEX idx_course_cohort_course_base_id ON course_cohort (course_base_id);
CREATE UNIQUE INDEX uq_course_cohort_invitation_code_active
    ON course_cohort (invitation_code)
    WHERE is_active = TRUE AND invitation_code IS NOT NULL;

CREATE TABLE course_integration (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    provider_type VARCHAR(50) NOT NULL,
    organization_name VARCHAR(200) NOT NULL,
    installation_id VARCHAR(255),
    credential_ref VARCHAR(255),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_course_integration_active
    ON course_integration (course_cohort_id, provider_type)
    WHERE is_active = TRUE;

CREATE TABLE course_cohort_professor (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    professor_id UUID NOT NULL,
    role VARCHAR(30) NOT NULL
        CHECK (role IN ('MANAGER', 'PROFESSOR', 'PROFESSOR_READ_ONLY')),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_course_cohort_professor_active
    ON course_cohort_professor (course_cohort_id, professor_id)
    WHERE is_active = TRUE;

CREATE TABLE student_roster (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    student_number VARCHAR(30) NOT NULL,
    institutional_email VARCHAR(150) NOT NULL,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_student_roster_active
    ON student_roster (course_cohort_id, student_number)
    WHERE is_active = TRUE;

CREATE TABLE enrollment (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    student_id UUID NOT NULL,
    enrollment_type VARCHAR(50) NOT NULL,
    enrolled_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'VALIDATED', 'REJECTED')),
    final_academic_status VARCHAR(50),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_enrollment_active
    ON enrollment (course_cohort_id, student_id)
    WHERE is_active = TRUE;

CREATE TABLE class (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    scheduled_datetime TIMESTAMP NOT NULL,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE attendance (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    class_id UUID NOT NULL REFERENCES class(id),
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    status VARCHAR(20) NOT NULL,
    observations VARCHAR(255),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_attendance_active
    ON attendance (class_id, enrollment_id) WHERE is_active = TRUE;

CREATE TABLE cohort_group (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    name VARCHAR(100) NOT NULL,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE cohort_group_member (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    cohort_group_id UUID NOT NULL REFERENCES cohort_group(id),
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_cohort_group_member_active
    ON cohort_group_member (cohort_group_id, enrollment_id)
    WHERE is_active = TRUE;

CREATE TABLE course_section (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    title VARCHAR(200) NOT NULL,
    description TEXT,
    order_index INT NOT NULL DEFAULT 0,
    settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE course_activity (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_section_id UUID NOT NULL REFERENCES course_section(id),
    title VARCHAR(200) NOT NULL,
    html_description TEXT,
    activity_type VARCHAR(50) NOT NULL,
    completion_tracking_mode VARCHAR(30) NOT NULL DEFAULT 'NONE'
        CHECK (completion_tracking_mode IN ('NONE', 'MANUAL', 'AUTO_REQUIREMENTS')),
    object_key VARCHAR(500),
    external_url VARCHAR(1000),
    original_filename VARCHAR(255),
    mime_type VARCHAR(100),
    file_size BIGINT,
    settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE activity_restriction (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_activity_id UUID NOT NULL REFERENCES course_activity(id),
    restriction_type VARCHAR(50) NOT NULL,
    depends_on_activity_id UUID REFERENCES course_activity(id),
    required_status VARCHAR(50),
    required_score DECIMAL(5, 2),
    required_date TIMESTAMP,
    required_group_id UUID REFERENCES cohort_group(id),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE student_activity_completion (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_activity_id UUID NOT NULL REFERENCES course_activity(id),
    enrollment_id UUID NOT NULL REFERENCES enrollment(id),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    score DECIMAL(5, 2),
    completion_datetime TIMESTAMP,
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_student_activity_completion_active
    ON student_activity_completion (course_activity_id, enrollment_id)
    WHERE is_active = TRUE;

INSERT INTO system_parameter (category, code, name, description)
VALUES
    ('PROVIDER_TYPE', 'GITHUB', 'GitHub', 'Integración con GitHub Organization'),
    ('PROVIDER_TYPE', 'GITLAB', 'GitLab', 'Integración con GitLab Groups'),
    ('ACTIVITY_TYPE', 'FILE', 'Archivo', 'Archivo descargable o visualizable'),
    ('ACTIVITY_TYPE', 'LINK', 'Enlace', 'Enlace a recurso externo'),
    ('ACTIVITY_TYPE', 'GITHUB_REPO', 'Repositorio GitHub', 'Asignación basada en Git'),
    ('ACTIVITY_TYPE', 'QUIZ', 'Cuestionario', 'Examen o test dinámico'),
    ('ENROLLMENT_TYPE', 'ROSTER_MATCH', 'Por padrón', 'Alumno habilitado mediante padrón'),
    ('ENROLLMENT_TYPE', 'INVITATION_CODE', 'Código con aprobación', 'Inscripción mediante código'),
    ('ENROLLMENT_TYPE', 'MANUAL_TEACHER', 'Carga manual', 'Alta manual del profesor');
