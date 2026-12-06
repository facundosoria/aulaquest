-- Organization audit entries share the business transaction and retain historical names.
CREATE TABLE administration.audit_entry (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    entity_type VARCHAR(64) NOT NULL,
    entity_key VARCHAR(100) NOT NULL,
    entity_label VARCHAR(200) NOT NULL,
    actor_id VARCHAR(100),
    actor_name VARCHAR(200),
    actor_role VARCHAR(20),
    actor_kind VARCHAR(10) NOT NULL,
    old_value JSONB,
    new_value JSONB,
    reason TEXT,
    course_id UUID,
    correlation_id VARCHAR(100),
    source VARCHAR(50) NOT NULL,
    source_event_id VARCHAR(100),
    CONSTRAINT ck_audit_entry_actor_kind CHECK (actor_kind IN ('PERSON', 'SERVICE', 'SYSTEM'))
);

CREATE UNIQUE INDEX uq_audit_entry_source_event
    ON administration.audit_entry (source, source_event_id) WHERE source_event_id IS NOT NULL;
CREATE INDEX idx_audit_entry_org_time
    ON administration.audit_entry (organization_id, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_time_asc
    ON administration.audit_entry (organization_id, occurred_at ASC, id DESC);
CREATE INDEX idx_audit_entry_org_event
    ON administration.audit_entry (organization_id, event_type, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_event_desc
    ON administration.audit_entry (organization_id, event_type DESC, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_entity_type
    ON administration.audit_entry (organization_id, entity_type, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_entity_type_desc
    ON administration.audit_entry (organization_id, entity_type DESC, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_entity_key
    ON administration.audit_entry (organization_id, entity_key, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_entity_key_desc
    ON administration.audit_entry (organization_id, entity_key DESC, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_actor
    ON administration.audit_entry (organization_id, actor_id, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_course
    ON administration.audit_entry (organization_id, course_id, occurred_at DESC, id DESC) WHERE course_id IS NOT NULL;
CREATE INDEX idx_audit_entry_org_label_sort
    ON administration.audit_entry (organization_id, lower(entity_label) ASC, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_label_sort_desc
    ON administration.audit_entry (organization_id, lower(entity_label) DESC, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_actor_name_sort
    ON administration.audit_entry (organization_id, lower(actor_name) ASC NULLS LAST, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_entry_org_actor_name_sort_desc
    ON administration.audit_entry (organization_id, lower(actor_name) DESC NULLS LAST, occurred_at DESC, id DESC);

-- Append-only guard: UPDATE, DELETE, and TRUNCATE are rejected at DB level.
-- Emergency maintenance or purge by the DB owner must explicitly disable both triggers temporarily.
CREATE FUNCTION administration.audit_entry_append_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'administration.audit_entry is append-only';
END
$$;

CREATE TRIGGER trg_audit_entry_append_only
    BEFORE UPDATE OR DELETE ON administration.audit_entry
    FOR EACH ROW EXECUTE FUNCTION administration.audit_entry_append_only();

CREATE TRIGGER trg_audit_entry_append_only_truncate
    BEFORE TRUNCATE ON administration.audit_entry
    FOR EACH STATEMENT EXECUTE FUNCTION administration.audit_entry_append_only();

-- Optional acceleration: install pg_trgm only when available and permitted; index DDL errors still fail loudly.
DO $$
DECLARE
    v_trgm_ready boolean := EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm');
BEGIN
    IF NOT v_trgm_ready AND EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'pg_trgm') THEN
        BEGIN
            CREATE EXTENSION IF NOT EXISTS pg_trgm;
            v_trgm_ready := true;
        EXCEPTION WHEN insufficient_privilege OR feature_not_supported THEN
            RAISE WARNING 'pg_trgm extension could not be created (%): GIN search indexes skipped, q search still works', SQLERRM;
        END;
    ELSIF NOT v_trgm_ready THEN
        RAISE WARNING 'pg_trgm extension unavailable: GIN search indexes skipped, q search still works';
    END IF;

    IF v_trgm_ready THEN
        CREATE INDEX idx_audit_entry_search_key
            ON administration.audit_entry USING gin (lower(entity_key) gin_trgm_ops);
        CREATE INDEX idx_audit_entry_search_label
            ON administration.audit_entry USING gin (lower(entity_label) gin_trgm_ops);
        CREATE INDEX idx_audit_entry_search_actor
            ON administration.audit_entry USING gin (lower(actor_name) gin_trgm_ops);
        CREATE INDEX idx_audit_entry_search_reason
            ON administration.audit_entry USING gin (lower(reason) gin_trgm_ops);
    END IF;
END
$$;

-- Administration has no RLS; tenant isolation remains an organization predicate.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        GRANT USAGE ON SCHEMA administration TO backoffice_rls;
        GRANT SELECT ON administration.audit_entry TO backoffice_rls;
    ELSE
        RAISE WARNING 'Role backoffice_rls does not exist: grant USAGE on administration and SELECT on administration.audit_entry after creating it.';
    END IF;
EXCEPTION WHEN insufficient_privilege THEN
    RAISE WARNING 'Audit read grant not applied (%): grant USAGE on administration and SELECT on administration.audit_entry manually.', SQLERRM;
END
$$;
