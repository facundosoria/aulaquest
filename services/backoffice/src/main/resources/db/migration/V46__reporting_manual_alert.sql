-- =========================================================================
-- V46: Manual alerts (Taiga #11865, HU23)
-- An alert a teacher or ADMIN writes for chosen students of a course, with no threshold behind it.
-- It lives apart from reporting.alert, which requires threshold_id, indicator and current_value and
-- is closed by the evaluation engine. Each student notice is stored in reporting.notice_dispatch
-- (V38) and travels through the outbox, so this table keeps no recipient rows.
-- =========================================================================

CREATE TABLE IF NOT EXISTS reporting.manual_alert (
    id              UUID         PRIMARY KEY,
    idempotency_key VARCHAR(200) NOT NULL,
    course_id       VARCHAR(64)  NOT NULL,
    title           VARCHAR(120) NOT NULL,
    message         VARCHAR(450) NOT NULL,
    recipients      VARCHAR(16)  NOT NULL,
    notices_count   INTEGER      NOT NULL,
    created_by      VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,

    CONSTRAINT uq_manual_alert_idempotency UNIQUE (created_by, idempotency_key),
    CONSTRAINT ck_manual_alert_course_not_blank CHECK (btrim(course_id) <> ''),
    CONSTRAINT ck_manual_alert_course_not_scope_marker CHECK (course_id <> 'ALL'),
    CONSTRAINT ck_manual_alert_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_manual_alert_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT ck_manual_alert_recipients CHECK (recipients IN ('ALL_COURSE', 'SELECTED')),
    CONSTRAINT ck_manual_alert_notices_count CHECK (notices_count > 0)
);

CREATE INDEX IF NOT EXISTS idx_manual_alert_course_created
    ON reporting.manual_alert (course_id, created_at DESC);

COMMENT ON TABLE reporting.manual_alert IS
    'Alert written by a teacher or ADMIN and sent as a notice to students of one course (#11865).';
COMMENT ON COLUMN reporting.manual_alert.idempotency_key IS
    'Client key, unique per author: a repeated key replays the alert only when request_hash matches.';
COMMENT ON COLUMN reporting.manual_alert.request_hash IS
    'SHA-256 of the normalized request (course, title, message, recipients, sorted student ids).';
COMMENT ON COLUMN reporting.manual_alert.title IS
    'Names the alert in the Backoffice list; the student notice carries only the message.';

-- Same course scope as reporting.alert (V23): a professor reads and writes only the course the
-- request resolved to; ADMIN with no course gets 'ALL'.
ALTER TABLE reporting.manual_alert ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.manual_alert FORCE ROW LEVEL SECURITY;
CREATE POLICY manual_alert_by_course ON reporting.manual_alert
    USING (current_setting('app.current_course', true) = 'ALL'
           OR course_id = current_setting('app.current_course', true))
    WITH CHECK (current_setting('app.current_course', true) = 'ALL'
                OR course_id = current_setting('app.current_course', true));
