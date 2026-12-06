-- Schema only: deployment never decides which historical associations are wrong.
ALTER TABLE reporting.course_organization
    ADD COLUMN invalidated_at TIMESTAMPTZ,
    ADD COLUMN invalidation_reason VARCHAR(64),
    ADD CONSTRAINT ck_course_organization_invalidation CHECK (
        (invalidated_at IS NULL AND invalidation_reason IS NULL)
        OR (invalidated_at IS NOT NULL AND invalidation_reason IS NOT NULL
            AND btrim(invalidation_reason) <> '')
    );

CREATE INDEX idx_course_organization_active_org
    ON reporting.course_organization (organization_id, course_id)
    WHERE invalidated_at IS NULL;

-- Original ownership and evidence are retained even after an explicit rollback.
CREATE TABLE reporting.course_organization_repair (
    batch_id UUID NOT NULL,
    bad_course_id VARCHAR(64) NOT NULL,
    organization_id UUID NOT NULL,
    original_registered_at TIMESTAMPTZ NOT NULL,
    correct_cohort_id VARCHAR(64) NOT NULL,
    source_event_id UUID NOT NULL,
    review_reference TEXT NOT NULL CHECK (btrim(review_reference) <> ''),
    applied_at TIMESTAMPTZ NOT NULL,
    applied_by TEXT NOT NULL,
    restored_at TIMESTAMPTZ,
    restored_by TEXT,
    PRIMARY KEY (batch_id, bad_course_id),
    CONSTRAINT ck_course_repair_distinct_ids CHECK (bad_course_id <> correct_cohort_id),
    CONSTRAINT ck_course_repair_restoration CHECK (
        (restored_at IS NULL AND restored_by IS NULL)
        OR (restored_at IS NOT NULL AND restored_by IS NOT NULL)
    )
);

COMMENT ON TABLE reporting.course_organization_repair IS
    'Operator-only repair evidence; retained original associations, never a reporting API read model';

-- V20 grants SELECT on future reporting tables to backoffice_rls by default.
-- This cross-tenant operator journal must not inherit that reporting access.
REVOKE ALL ON reporting.course_organization_repair FROM PUBLIC;
DO $privileges$
BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        REVOKE ALL ON reporting.course_organization_repair FROM backoffice_rls;
    END IF;
END
$privileges$;
