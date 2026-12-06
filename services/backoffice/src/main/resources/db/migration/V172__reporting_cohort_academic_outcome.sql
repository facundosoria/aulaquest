-- V172 (tpi-course#289): final academic status counts of the archived cohorts.
--
-- Courses (T02) adds two fields to COURSE_COHORT_ARCHIVED (event_version stays 1): the number of
-- active VALIDATED enrollments that ended in each final academic status, as a map of the literal
-- code to its count, and the total of those enrollments. This table keeps them, one row per cohort,
-- as they came: COUNTS ONLY, never an enrollment, a student or an instant. Which codes mean
-- "promoted" or "dropped out" is decided by the Backoffice when it computes the rates, not here, so
-- a code nobody knows yet is stored and counted in the total.
--
-- course_id is the cohort, as in the survey summaries (V22). The archive is terminal, so a row is
-- written once; a replay of the same event replaces it with the same numbers.
--
-- Row level security is the one of the survey summaries (V150): a transaction sees the cohorts of
-- its organization and, inside it, the course it names or every course for ALL.

CREATE TABLE reporting.cohort_academic_outcome (
    course_id              VARCHAR(64) NOT NULL,
    organization_id        UUID        NOT NULL,
    validated_enrollments  INT         NOT NULL,
    status_counts          JSONB       NOT NULL,

    CONSTRAINT pk_cohort_academic_outcome PRIMARY KEY (course_id),
    CONSTRAINT ck_cohort_academic_outcome_course_not_blank CHECK (btrim(course_id) <> ''),
    -- ALL is the marker of the platform scope in the RLS policies: no course may be called that.
    CONSTRAINT ck_cohort_academic_outcome_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_cohort_academic_outcome_validated CHECK (validated_enrollments >= 0),
    CONSTRAINT ck_cohort_academic_outcome_counts_object CHECK (jsonb_typeof(status_counts) = 'object')
);

CREATE INDEX idx_cohort_academic_outcome_org ON reporting.cohort_academic_outcome (organization_id);

ALTER TABLE reporting.cohort_academic_outcome ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.cohort_academic_outcome FORCE ROW LEVEL SECURITY;
CREATE POLICY cohort_academic_outcome_by_organization_course ON reporting.cohort_academic_outcome
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

-- Courses publishes one more event the Backoffice now reads. The contract of the survey summaries
-- (V170) already marked the theme as agreed.
UPDATE reporting.source_contract
SET event_types = 'ROSTER_UPDATED,SURVEY_SUBMITTED,SURVEY_SUMMARY_CLOSED,COURSE_COHORT_ARCHIVED'
WHERE source_team = 'T02';
