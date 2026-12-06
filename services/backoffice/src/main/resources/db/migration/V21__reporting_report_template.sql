-- V21 (US-15, 15-T3): saved templates of the dynamic reports.
--
-- A template is a report definition (metrics, grouping, period...) that a
-- user saves to run again. It is private to its owner: the application reads
-- and writes it only filtered by owner_id, and that includes the ADMIN.
--
-- config holds the definition as a JSON document. It is configuration only:
-- no student, no survey answer and no result, so a template carries no
-- report data.
--
-- There is no row level security policy on this table, on purpose. The
-- policies of V20 and V28 show the rows of the course the transaction names,
-- and an owner lists their templates across every course, which such a
-- policy would hide. Privacy rests on the owner filter, which the tests of
-- the service and of the endpoints cover. The course of a template is
-- authorized when it is saved and again when it is run.
--
-- course_id is null for a template of the platform (ADMIN only). No course
-- may be called ALL: it is the marker of the platform scope.
--
-- created_at and updated_at tell support when a template was saved and when
-- it last changed. The application sets updated_at on every change.

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE IF NOT EXISTS reporting.report_template (
    id           BIGSERIAL    PRIMARY KEY,
    owner_id     VARCHAR(64)  NOT NULL,
    name         VARCHAR(100) NOT NULL,
    course_id    VARCHAR(64),
    config       JSONB        NOT NULL,
    is_favorite  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_report_template_owner_not_blank CHECK (btrim(owner_id) <> ''),
    CONSTRAINT ck_report_template_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT ck_report_template_course_not_blank CHECK (course_id IS NULL OR btrim(course_id) <> ''),
    CONSTRAINT ck_report_template_course_not_scope_marker CHECK (course_id IS NULL OR course_id <> 'ALL')
);

CREATE INDEX IF NOT EXISTS idx_report_template_owner ON reporting.report_template (owner_id);
