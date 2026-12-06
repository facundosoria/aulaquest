-- Moodle-style restriction sets shared by sections and future activities.
-- The legacy activity_restriction table is preserved because it also carries
-- academic-progress fields that belong to a later user story.

CREATE TABLE content_restriction_set (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_section_id UUID REFERENCES course_section(id),
    course_activity_id UUID REFERENCES course_activity(id),
    combination_operator VARCHAR(10) NOT NULL
        CHECK (combination_operator IN ('ALL', 'ANY')),
    on_unmet VARCHAR(10) NOT NULL
        CHECK (on_unmet IN ('HIDDEN', 'LOCKED')),
    created_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_content_restriction_single_target CHECK (
        (course_section_id IS NOT NULL AND course_activity_id IS NULL)
        OR (course_section_id IS NULL AND course_activity_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_content_restriction_active_section
    ON content_restriction_set (course_section_id)
    WHERE is_active = TRUE AND course_section_id IS NOT NULL;

CREATE UNIQUE INDEX uq_content_restriction_active_activity
    ON content_restriction_set (course_activity_id)
    WHERE is_active = TRUE AND course_activity_id IS NOT NULL;

CREATE TABLE content_restriction_condition (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    restriction_set_id UUID NOT NULL REFERENCES content_restriction_set(id),
    condition_type VARCHAR(10) NOT NULL
        CHECK (condition_type IN ('DATE', 'GROUP')),
    available_from TIMESTAMPTZ,
    available_until TIMESTAMPTZ,
    cohort_group_id UUID REFERENCES cohort_group(id),
    position INT NOT NULL CHECK (position >= 0),
    created_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_content_restriction_condition_shape CHECK (
        (condition_type = 'DATE'
            AND cohort_group_id IS NULL
            AND (available_from IS NOT NULL OR available_until IS NOT NULL)
            AND (available_from IS NULL OR available_until IS NULL
                OR available_from < available_until))
        OR
        (condition_type = 'GROUP'
            AND cohort_group_id IS NOT NULL
            AND available_from IS NULL
            AND available_until IS NULL)
    )
);

CREATE UNIQUE INDEX uq_content_restriction_active_position
    ON content_restriction_condition (restriction_set_id, position)
    WHERE is_active = TRUE;

CREATE INDEX idx_content_restriction_active_set
    ON content_restriction_condition (restriction_set_id, is_active, position);

CREATE TABLE content_restriction_set_audit
    (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE content_restriction_condition_audit
    (LIKE system_parameter_audit INCLUDING DEFAULTS);

CREATE TRIGGER trg_content_restriction_set_audit
    AFTER INSERT OR UPDATE OR DELETE ON content_restriction_set
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();

CREATE TRIGGER trg_content_restriction_condition_audit
    AFTER INSERT OR UPDATE OR DELETE ON content_restriction_condition
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();
