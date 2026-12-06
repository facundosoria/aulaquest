-- V22 (HU13, Taiga #319): survey summary behind the CSAT KPIs.
--
-- One row per course and survey dimension, holding COUNTS ONLY, as T02
-- delivers them: how many answers each star got, the abstentions and whether
-- the survey already closed. It never holds an individual answer, an author,
-- a teacher, or any date or time (RF-ENC-04, RF-ENC-12).
--
-- There is deliberately no created/updated column. Two readings of a "last
-- updated" instant, or of the counts, taken some time apart would rebuild the
-- moment each answer arrived, which the PRD forbids storing. Freshness of the
-- ingestion is already tracked elsewhere (reporting.ingestion_counter, V15).
--
-- Only the course and content surveys belong to a course. The platform survey
-- is not tied to one, so it is out of this table until T02 defines it.
--
-- survey_closed means "the survey ended and no more answers will come". It is
-- what lets the results be shown (RF-ENC-13); the course closing alone is
-- not enough because the survey is triggered when the course closes.
--
-- Row Level Security by course is added once V20 (reporting RLS) defines the
-- mechanism it relies on, so this table is not exposed to PROFESSOR reads yet.

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE IF NOT EXISTS reporting.survey_summary (
    course_id      VARCHAR(64) NOT NULL,
    dimension      VARCHAR(16) NOT NULL,
    one_star       INT         NOT NULL DEFAULT 0,
    two_stars      INT         NOT NULL DEFAULT 0,
    three_stars    INT         NOT NULL DEFAULT 0,
    four_stars     INT         NOT NULL DEFAULT 0,
    five_stars     INT         NOT NULL DEFAULT 0,
    abstentions    INT         NOT NULL DEFAULT 0,
    survey_closed  BOOLEAN     NOT NULL DEFAULT FALSE,

    CONSTRAINT pk_survey_summary PRIMARY KEY (course_id, dimension),
    CONSTRAINT ck_survey_summary_course_not_blank CHECK (btrim(course_id) <> ''),
    -- ALL is the marker of the platform scope in the RLS of V20: no course
    -- may be called that, or a professor asking for "ALL" would read every course.
    CONSTRAINT ck_survey_summary_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_survey_summary_dimension CHECK (dimension IN ('COURSE', 'CONTENT')),
    CONSTRAINT ck_survey_summary_one_star CHECK (one_star >= 0),
    CONSTRAINT ck_survey_summary_two_stars CHECK (two_stars >= 0),
    CONSTRAINT ck_survey_summary_three_stars CHECK (three_stars >= 0),
    CONSTRAINT ck_survey_summary_four_stars CHECK (four_stars >= 0),
    CONSTRAINT ck_survey_summary_five_stars CHECK (five_stars >= 0),
    CONSTRAINT ck_survey_summary_abstentions CHECK (abstentions >= 0)
);
