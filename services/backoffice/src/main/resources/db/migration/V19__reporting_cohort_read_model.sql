-- =========================================================================
-- V19: Reporting Cohort Read Model (Task #303)
-- Creates cohort_roster and student_activity_summary tables in reporting schema
-- =========================================================================

CREATE SCHEMA IF NOT EXISTS reporting;

-- Padrón de alumnos matriculados por curso/cohorte (sincronizado desde T02).
CREATE TABLE IF NOT EXISTS reporting.cohort_roster (
    course_id   VARCHAR(64)  NOT NULL,
    student_id  VARCHAR(64)  NOT NULL,
    enrolled_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    source      VARCHAR(32)  NOT NULL DEFAULT 'T02_SYNC',

    CONSTRAINT pk_cohort_roster PRIMARY KEY (course_id, student_id),
    CONSTRAINT ck_cohort_roster_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_cohort_roster_student_not_blank CHECK (btrim(student_id) <> '')
);

CREATE INDEX IF NOT EXISTS idx_cohort_roster_course_id
    ON reporting.cohort_roster (course_id);

-- Resumen analítico de actividad y nivel de riesgo por alumno y curso.
CREATE TABLE IF NOT EXISTS reporting.student_activity_summary (
    course_id            VARCHAR(64)  NOT NULL,
    student_id           VARCHAR(64)  NOT NULL,
    last_activity_at     TIMESTAMPTZ,
    attempts             INT          NOT NULL DEFAULT 0,
    passed               INT          NOT NULL DEFAULT 0,
    failed               INT          NOT NULL DEFAULT 0,
    lives_exhausted      INT          NOT NULL DEFAULT 0,
    risk_level           VARCHAR(16)  NOT NULL DEFAULT 'GREEN',
    risk_factors         VARCHAR(255),
    risk_computed_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    previous_risk_level  VARCHAR(16),

    CONSTRAINT pk_student_activity_summary PRIMARY KEY (course_id, student_id),
    CONSTRAINT ck_student_activity_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_student_activity_student_not_blank CHECK (btrim(student_id) <> ''),
    CONSTRAINT ck_student_activity_attempts_non_negative CHECK (attempts >= 0),
    CONSTRAINT ck_student_activity_passed_non_negative CHECK (passed >= 0),
    CONSTRAINT ck_student_activity_failed_non_negative CHECK (failed >= 0),
    CONSTRAINT ck_student_activity_lives_non_negative CHECK (lives_exhausted >= 0),
    CONSTRAINT ck_student_activity_risk_level CHECK (risk_level IN ('GREEN', 'YELLOW', 'RED'))
);

CREATE INDEX IF NOT EXISTS idx_student_activity_course_id
    ON reporting.student_activity_summary (course_id);

CREATE INDEX IF NOT EXISTS idx_student_activity_course_risk
    ON reporting.student_activity_summary (course_id, risk_level);
