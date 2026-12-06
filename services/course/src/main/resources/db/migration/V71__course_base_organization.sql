-- A Course Base is owned by exactly one organization and the column has no default:
-- a row written without organization context must fail, never land in another tenant.
ALTER TABLE course_base ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX idx_course_base_organization_id ON course_base (organization_id);
CREATE INDEX idx_course_base_org_institution_active
    ON course_base (organization_id, institution_id) WHERE is_active = TRUE;

-- Cohorts and their descendants inherit the organization through course_base.
-- Audit snapshots acquire the column automatically through audit_operational_row().
