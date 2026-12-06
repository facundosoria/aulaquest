-- V174 (tpi-practical-challenge#256): attempt counts of each course, as Practicals (T05) answers them.
--
-- Practicals exposes GET /api/practical-challenge/courses/{course_cohort_id}/attempts/summary
-- (tpi-practical-challenge#293): the attempts of a course cohort, how many were submitted and how
-- many were submitted after the deadline. Its events carry neither fact, so the Backoffice asks for
-- the figures every few minutes and keeps the last answer of each course here: COUNTS ONLY, never an
-- attempt, a student or an instant of a submission. They feed the "late submissions" metric of the
-- dynamic report builder, which is a figure of the course (the snapshot is cumulative, so the period
-- of a report does not apply to it).
--
-- course_id is the cohort, as in the survey summaries (V22) and the final statuses (V172).
--
-- Row level security is the one of the final statuses (V172): a transaction sees the courses of its
-- organization and, inside it, the course it names or every course for ALL. The refresh job writes
-- with the SYSTEM scope.

CREATE TABLE reporting.practice_course_summary (
    course_id           VARCHAR(64)  NOT NULL,
    organization_id     UUID         NOT NULL,
    attempts_total      INT          NOT NULL,
    attempts_submitted  INT          NOT NULL,
    attempts_late       INT          NOT NULL,
    synced_at           TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_practice_course_summary PRIMARY KEY (course_id),
    CONSTRAINT ck_practice_course_summary_course_not_blank CHECK (btrim(course_id) <> ''),
    -- ALL is the marker of the platform scope in the RLS policies: no course may be called that.
    CONSTRAINT ck_practice_course_summary_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_practice_course_summary_counts CHECK (
        attempts_total >= 0 AND attempts_submitted >= 0 AND attempts_late >= 0
        AND attempts_submitted <= attempts_total AND attempts_late <= attempts_submitted)
);

CREATE INDEX idx_practice_course_summary_org ON reporting.practice_course_summary (organization_id);

ALTER TABLE reporting.practice_course_summary ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.practice_course_summary FORCE ROW LEVEL SECURITY;
CREATE POLICY practice_course_summary_by_organization_course ON reporting.practice_course_summary
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

-- The T05 row of reporting.source_contract is NOT touched here on purpose. The catalog of the dynamic
-- report builder offers "late submissions" only when that theme is AGREED, and it cannot be agreed yet:
-- Practicals' summary endpoint asks for a person (@RequirePerson, X-User-Id) and no service scope
-- exists for it (2026-P4-BE/tpi-practical-challenge#529). Announcing the metric now would give every
-- administrator a checkbox that always answers empty cells. A later migration moves T05 to
-- KAFKA_REST / AGREED once Practicals confirms the service access; until then the metric stays
-- AWAITING_CONTRACT in every environment, whatever REPORTING_PRACTICE_SYNC_ENABLED says.
