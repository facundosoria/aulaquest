ALTER TABLE content_restriction_condition
    DROP CONSTRAINT ck_content_restriction_condition_shape;

ALTER TABLE content_restriction_condition
    ALTER COLUMN condition_type TYPE VARCHAR(32),
    ADD COLUMN required_section_id UUID REFERENCES course_section(id);

ALTER TABLE content_restriction_condition
    ADD CONSTRAINT ck_content_restriction_condition_type
        CHECK (condition_type IN ('DATE', 'GROUP', 'SECTION_COMPLETED')),
    ADD CONSTRAINT ck_content_restriction_condition_shape CHECK (
        (condition_type = 'DATE'
            AND cohort_group_id IS NULL
            AND required_section_id IS NULL
            AND (available_from IS NOT NULL OR available_until IS NOT NULL)
            AND (available_from IS NULL OR available_until IS NULL
                OR available_from < available_until))
        OR
        (condition_type = 'GROUP'
            AND cohort_group_id IS NOT NULL
            AND required_section_id IS NULL
            AND available_from IS NULL
            AND available_until IS NULL)
        OR
        (condition_type = 'SECTION_COMPLETED'
            AND required_section_id IS NOT NULL
            AND cohort_group_id IS NULL
            AND available_from IS NULL
            AND available_until IS NULL)
    );

CREATE INDEX idx_content_restriction_required_section
    ON content_restriction_condition (required_section_id)
    WHERE is_active = TRUE AND required_section_id IS NOT NULL;
