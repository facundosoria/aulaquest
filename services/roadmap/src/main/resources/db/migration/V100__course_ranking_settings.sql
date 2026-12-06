CREATE TABLE course_ranking_settings (
    organization_id UUID NOT NULL,
    course_cohort_id UUID NOT NULL,
    visibility VARCHAR(7) NOT NULL CHECK (visibility IN ('COMPACT', 'FULL')),
    PRIMARY KEY (organization_id, course_cohort_id)
);
