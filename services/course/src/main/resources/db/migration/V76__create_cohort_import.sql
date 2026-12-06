CREATE TABLE cohort_import (
 import_id UUID PRIMARY KEY, organization_id UUID, cohort_id UUID,
 payload JSONB NOT NULL, payload_hash VARCHAR(64) NOT NULL,
 status VARCHAR(20) NOT NULL, created_by UUID NOT NULL,
 created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
);
CREATE TABLE cohort_import_step (
 import_id UUID NOT NULL REFERENCES cohort_import(import_id) ON DELETE CASCADE,
 step_key VARCHAR(160) NOT NULL, service VARCHAR(80) NOT NULL,
 resource_id UUID, status VARCHAR(20) NOT NULL, error_code VARCHAR(120),
 created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL,
 PRIMARY KEY (import_id, step_key)
);
CREATE INDEX idx_cohort_import_created_by ON cohort_import(created_by);
