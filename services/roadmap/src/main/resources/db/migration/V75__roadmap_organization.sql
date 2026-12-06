ALTER TABLE roadmap ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_roadmap_organization_course ON roadmap (organization_id, course_cohort_id);

ALTER TABLE course_settings ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_course_settings_organization_course ON course_settings (organization_id, course_cohort_id);

-- System badges are the only global rows (organization_id NULL); every other badge belongs to an organization.
ALTER TABLE badge ADD COLUMN organization_id UUID;
ALTER TABLE badge ADD CONSTRAINT ck_badge_organization_required
    CHECK (organization_id IS NOT NULL OR origin = 'SYSTEM');
CREATE INDEX ix_badge_organization_course ON badge (organization_id, course_cohort_id);

ALTER TABLE course_mentor ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_course_mentor_organization_course ON course_mentor (organization_id, course_cohort_id);
