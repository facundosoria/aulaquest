-- V25 (HU09, Taiga #295, #296, #297): Asynchronous report export jobs.
--
-- Stores export requests, job execution state, expiration dates,
-- and generated binary payloads (CSV) for secure download with 24h expiration.

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE IF NOT EXISTS reporting.export_job (
    id              UUID                        NOT NULL,
    requester_id    VARCHAR(100)                NOT NULL,
    requester_role  VARCHAR(50)                 NOT NULL,
    course_id       VARCHAR(100),
    export_type     VARCHAR(50)                 NOT NULL,
    format          VARCHAR(20)                 NOT NULL DEFAULT 'CSV',
    status          VARCHAR(30)                 NOT NULL,
    file_content    BYTEA,
    file_name       VARCHAR(255),
    error_message   VARCHAR(500),
    download_url    VARCHAR(255),
    expires_at      TIMESTAMP WITH TIME ZONE    NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE    NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_export_job PRIMARY KEY (id),
    CONSTRAINT ck_export_job_status CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED', 'EXPIRED')),
    CONSTRAINT ck_export_job_format CHECK (format IN ('CSV')),
    CONSTRAINT ck_export_job_type CHECK (export_type IN ('COHORT_SUMMARY', 'TEACHER_PANEL', 'DYNAMIC_METRICS')),
    CONSTRAINT ck_export_job_requester_not_blank CHECK (btrim(requester_id) <> '')
);

CREATE INDEX IF NOT EXISTS idx_export_job_requester_id ON reporting.export_job (requester_id);
CREATE INDEX IF NOT EXISTS idx_export_job_status ON reporting.export_job (status);
CREATE INDEX IF NOT EXISTS idx_export_job_course_id ON reporting.export_job (course_id);
