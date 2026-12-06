-- Cola durable de sincronizaciones de unidades con Courses (T-37.2).
-- El trabajo vive en Postgres: un timeout del Gateway no lo pierde y varias
-- réplicas pueden repartirlo con el UPDATE condicional del worker.
CREATE TABLE roadmap_sync_job (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    requested_by UUID NOT NULL,
    trace_id VARCHAR(64),
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    attempts INTEGER NOT NULL DEFAULT 0,
    last_error_code VARCHAR(64),
    last_error_status INTEGER,
    created INTEGER NOT NULL DEFAULT 0,
    renamed INTEGER NOT NULL DEFAULT 0,
    reordered INTEGER NOT NULL DEFAULT 0,
    removed INTEGER NOT NULL DEFAULT 0,
    remote INTEGER NOT NULL DEFAULT 0,
    locked_by VARCHAR(128),
    locked_until TIMESTAMP WITH TIME ZONE,
    heartbeat_at TIMESTAMP WITH TIME ZONE,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    active_slot UUID,
    CONSTRAINT uq_roadmap_sync_job_idempotency UNIQUE (course_cohort_id, idempotency_key),
    CONSTRAINT uq_roadmap_sync_job_active UNIQUE (course_cohort_id, active_slot)
);

CREATE INDEX ix_roadmap_sync_job_claim ON roadmap_sync_job (organization_id, status, next_attempt_at);
CREATE INDEX ix_roadmap_sync_job_cohort ON roadmap_sync_job (course_cohort_id, requested_at);
CREATE INDEX ix_roadmap_sync_job_cleanup ON roadmap_sync_job (organization_id, status, finished_at);
