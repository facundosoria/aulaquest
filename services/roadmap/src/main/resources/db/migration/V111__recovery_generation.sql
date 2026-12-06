-- Recuperación automática de vida (HU de recuperación asistida).
-- Un job por sección orquesta la generación con IA, la revisión docente y la
-- publicación. El nodo de recuperación no se crea hasta publicar.
CREATE TABLE recovery_generation_job (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    roadmap_id UUID NOT NULL,
    section_id UUID NOT NULL,
    source_node_id UUID,
    source_challenge_id UUID,
    trigger_type VARCHAR(16) NOT NULL,
    modality VARCHAR(16) NOT NULL,
    status VARCHAR(24) NOT NULL,
    current_challenge_id UUID,
    reviewed_by UUID,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    error_code VARCHAR(64),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    active_slot UUID,
    CONSTRAINT uq_recovery_job_active UNIQUE (section_id, active_slot)
);

CREATE INDEX ix_recovery_job_cohort ON recovery_generation_job (organization_id, course_cohort_id, created_at);
CREATE INDEX ix_recovery_job_section ON recovery_generation_job (organization_id, section_id, status);
CREATE INDEX ix_recovery_job_retry ON recovery_generation_job (organization_id, status, next_attempt_at);

-- Desafíos publicados o en borrador que pertenecen al pool de recuperación de
-- una sección. Los generados por IA llevan origin=RECOVERY y la biblioteca
-- genérica los excluye; los nodos de la sección ya entran al pool por nodo.
CREATE TABLE recovery_challenge_candidate (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    roadmap_id UUID NOT NULL,
    section_id UUID NOT NULL,
    job_id UUID,
    challenge_id UUID NOT NULL,
    title VARCHAR(160),
    type VARCHAR(16) NOT NULL,
    source VARCHAR(16) NOT NULL,
    origin VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    activated_at TIMESTAMP WITH TIME ZONE,
    deleted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_recovery_candidate_challenge UNIQUE (section_id, challenge_id)
);

CREATE INDEX ix_recovery_candidate_section ON recovery_challenge_candidate (organization_id, section_id, status);
CREATE INDEX ix_recovery_candidate_job ON recovery_challenge_candidate (organization_id, job_id);
