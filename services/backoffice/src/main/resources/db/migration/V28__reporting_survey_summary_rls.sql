-- V28 (HU13): row level security of the survey summary by course.
--
-- V20 gives the backoffice_rls role SELECT on every table of the reporting
-- schema, the ones that exist and the ones created later, and puts a policy
-- on each table that has a course_id. survey_summary (V22) came after it, so
-- without a policy here a report read, which runs as that role, would see the
-- surveys of every course, whatever course the scope names.
--
-- It is the same policy as V20: a transaction sees only the course it sets in
-- app.current_course, every course for ALL (ADMIN, the platform scope), and
-- nothing when it is unset (fail-closed). No course can be called ALL: V22
-- already rejects it.
--
-- FORCE applies the policy to the table owner too. A writer of this table,
-- the future ingestion of the T02 summaries, must therefore run in the
-- platform scope, unless the application connects as a superuser, who
-- bypasses RLS (see DEVELOPMENT.md, "Seguridad por fila de los reportes").

ALTER TABLE reporting.survey_summary ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.survey_summary FORCE ROW LEVEL SECURITY;
CREATE POLICY survey_summary_by_course ON reporting.survey_summary
    USING (current_setting('app.current_course', true) IN (course_id, 'ALL'))
    WITH CHECK (current_setting('app.current_course', true) IN (course_id, 'ALL'));
