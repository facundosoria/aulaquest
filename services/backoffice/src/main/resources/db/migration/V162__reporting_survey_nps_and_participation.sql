-- V162: survey NPS summary and participation counts (HU13, contract §7.2).
--
-- Adds participation aggregates (eligible_students and submissions) to
-- reporting.survey_summary and creates reporting.survey_nps_summary to hold
-- Net Promoter Score distributions (1 to 10) per course.
--
-- Holds COUNTS ONLY: no author, no student, no teacher and no date or time of
-- any kind (RF-ENC-04, RF-ENC-12). Row Level Security is enforced by course
-- and organization, matching the V28 and V150 policies. organization_id has no
-- default on purpose (an insert without it must fail) and is part of the key, so
-- two organizations can hold the same course id.

ALTER TABLE reporting.survey_summary
    ADD COLUMN IF NOT EXISTS eligible_students INT,
    ADD COLUMN IF NOT EXISTS submissions INT;

ALTER TABLE reporting.survey_summary
    ADD CONSTRAINT ck_survey_summary_eligible_students CHECK (eligible_students IS NULL OR eligible_students >= 0),
    ADD CONSTRAINT ck_survey_summary_submissions CHECK (submissions IS NULL OR submissions >= 0);

CREATE TABLE IF NOT EXISTS reporting.survey_nps_summary (
    course_id        VARCHAR(64) NOT NULL,
    organization_id  UUID        NOT NULL,
    score_1          INT         NOT NULL DEFAULT 0,
    score_2          INT         NOT NULL DEFAULT 0,
    score_3          INT         NOT NULL DEFAULT 0,
    score_4          INT         NOT NULL DEFAULT 0,
    score_5          INT         NOT NULL DEFAULT 0,
    score_6          INT         NOT NULL DEFAULT 0,
    score_7          INT         NOT NULL DEFAULT 0,
    score_8          INT         NOT NULL DEFAULT 0,
    score_9          INT         NOT NULL DEFAULT 0,
    score_10         INT         NOT NULL DEFAULT 0,

    CONSTRAINT pk_survey_nps_summary PRIMARY KEY (organization_id, course_id),
    CONSTRAINT ck_survey_nps_summary_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_survey_nps_summary_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_survey_nps_summary_score_1 CHECK (score_1 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_2 CHECK (score_2 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_3 CHECK (score_3 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_4 CHECK (score_4 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_5 CHECK (score_5 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_6 CHECK (score_6 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_7 CHECK (score_7 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_8 CHECK (score_8 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_9 CHECK (score_9 >= 0),
    CONSTRAINT ck_survey_nps_summary_score_10 CHECK (score_10 >= 0)
);

ALTER TABLE reporting.survey_nps_summary ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.survey_nps_summary FORCE ROW LEVEL SECURITY;

CREATE POLICY survey_nps_summary_by_organization_course ON reporting.survey_nps_summary
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        GRANT SELECT ON reporting.survey_nps_summary TO backoffice_rls;
    ELSE
        RAISE WARNING 'Role backoffice_rls does not exist: after creating it, grant SELECT on reporting.survey_nps_summary.';
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE WARNING 'Grant for backoffice_rls not applied (%). Apply it manually: GRANT SELECT ON reporting.survey_nps_summary TO backoffice_rls;', SQLERRM;
END $$;
