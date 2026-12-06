-- ============================================================================
-- V51: Flujo de instalacion de la GitHub App por cohorte
-- ============================================================================
-- La state se guarda solo como hash SHA-256 (64 hex). El valor crudo nunca se
-- persiste; se entrega una sola vez al iniciar el flujo. La fila liga la
-- cohorte y el actor que inicio la instalacion y se consume una sola vez.

CREATE TABLE cohort_git_installation_flow (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_cohort_id UUID NOT NULL REFERENCES course_cohort(id),
    actor_user_id UUID NOT NULL,
    provider_type VARCHAR(50) NOT NULL,
    state_hash CHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'CONSUMED', 'CANCELLED')),
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uq_cohort_git_installation_flow_state_hash
    ON cohort_git_installation_flow (state_hash);

CREATE UNIQUE INDEX uq_cohort_git_installation_flow_pending
    ON cohort_git_installation_flow (course_cohort_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_cohort_git_installation_flow_cohort
    ON cohort_git_installation_flow (course_cohort_id, status);

CREATE INDEX idx_cohort_git_installation_flow_expiry
    ON cohort_git_installation_flow (expires_at);
