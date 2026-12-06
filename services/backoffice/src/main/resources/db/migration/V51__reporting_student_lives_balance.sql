-- =========================================================================
-- V51: Current lives of each student, read from accounting-service (T08)
-- (V43 to V45 are PAR-27, SYS-07 and the export formats; V46 is the manual
-- alerts, V47 the parameter catalog capabilities, V48 the export filters and
-- V50 the T08 consumers of PAR-16 and PAR-17.)
-- The teacher panel draws hearts with them (HU24, C3-03). T08 keeps the
-- balance; this table is a read model of it, fed two ways:
--   * EVENT: LIFE_CREDITED / LIFE_DEBITED on accounting.events. Their
--     current_lives is the balance after the movement, so it is copied, never
--     added up. An event replaces any SEED / NO_ACCOUNT / LOOKUP_FAILED row;
--     between events the one with the later timestamp wins.
--   * SEED: GET .../lives-availability of T08, asked in the background for a
--     student without a row, or with a SEED / NO_ACCOUNT / LOOKUP_FAILED row
--     due again. A seed never replaces an EVENT row.
--   * NO_ACCOUNT: T08 answered 404 ACCOUNTING_ACCOUNT_NOT_FOUND. No lives;
--     kept so that the panel does not ask again on every refresh.
--   * LOOKUP_FAILED: T08 rejected that one student (400/409/422, an unusable
--     body or an isolated failure). No lives; asked again later. On a SEED row
--     it only moves as_of and the lives are kept.
-- as_of is the envelope timestamp of the event, or the instant the Backoffice
-- asked T08. current_lives may be above the max_lives of PAR-12 (PAR-12
-- lowered later): it is stored as T08 sends it.
-- reserved_lives of T08 is not kept: events do not carry it, so it would be
-- stale or empty most of the time (see DEVELOPMENT.md).
-- =========================================================================

CREATE TABLE IF NOT EXISTS reporting.student_lives_balance (
    course_id       VARCHAR(64)  NOT NULL,
    student_id      VARCHAR(64)  NOT NULL,
    current_lives   INT,
    source          VARCHAR(16)  NOT NULL,
    as_of           TIMESTAMPTZ  NOT NULL,
    last_event_id   VARCHAR(64),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT pk_student_lives_balance PRIMARY KEY (course_id, student_id),
    CONSTRAINT ck_lives_balance_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_lives_balance_student_not_blank CHECK (btrim(student_id) <> ''),
    -- Any letter case: the scope marker is compared without it elsewhere.
    CONSTRAINT ck_lives_balance_course_not_scope_marker CHECK (upper(course_id) <> 'ALL'),
    CONSTRAINT ck_lives_balance_source CHECK (source IN ('EVENT', 'SEED', 'NO_ACCOUNT', 'LOOKUP_FAILED')),
    CONSTRAINT ck_lives_balance_current_non_negative CHECK (current_lives >= 0),
    -- Only a student without an account, or one T08 rejected, has no lives.
    CONSTRAINT ck_lives_balance_lives_by_source
        CHECK ((source IN ('NO_ACCOUNT', 'LOOKUP_FAILED')) = (current_lives IS NULL)),
    -- An event always leaves its id, and only an event does.
    CONSTRAINT ck_lives_balance_event_id_by_source CHECK ((source = 'EVENT') = (last_event_id IS NOT NULL))
);
-- No index on course_id alone: the primary key starts with it.

-- Same policy as V20: a transaction sees only the course it sets in
-- app.current_course, or every course with ALL, and nothing when unset.
-- FORCE covers the owner too. backoffice_rls reads it through the default
-- privileges of V20.
ALTER TABLE reporting.student_lives_balance ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.student_lives_balance FORCE ROW LEVEL SECURITY;
CREATE POLICY student_lives_balance_by_course ON reporting.student_lives_balance
    USING (current_setting('app.current_course', true) IN (course_id, 'ALL'))
    WITH CHECK (current_setting('app.current_course', true) IN (course_id, 'ALL'));
