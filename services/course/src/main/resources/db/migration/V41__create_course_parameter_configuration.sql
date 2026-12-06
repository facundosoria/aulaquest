CREATE TABLE course_parameter_default (
    param_key VARCHAR(50) PRIMARY KEY,
    name VARCHAR(200),
    description VARCHAR(1000),
    parameter_value JSONB NOT NULL,
    global_version INTEGER NOT NULL,
    status VARCHAR(30),
    value_type VARCHAR(30),
    consumers JSONB,
    constraints JSONB,
    parameter_type VARCHAR(20) NOT NULL DEFAULT 'COURSE',
    updated_at TIMESTAMP
);

CREATE TABLE course_cohort_parameter_override (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    param_key VARCHAR(50) NOT NULL,
    parameter_value JSONB NOT NULL,
    based_on_global_version INTEGER NOT NULL,
    updated_by UUID,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revision INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_course_cohort_parameter_override UNIQUE (course_cohort_id, param_key)
);

CREATE INDEX idx_course_cohort_parameter_override_cohort
    ON course_cohort_parameter_override (course_cohort_id);
