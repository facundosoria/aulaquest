-- AI governance alerts for docente/ADMIN (G02 HU2/6, T01).
--
-- Renumbered to V17: develop took V15 for the phase-1 template catalogue and V16 for the market
-- notification type while this branch was open. The number has to be re-checked before every merge,
-- because develop moves fast and a duplicate version makes Flyway refuse to start.
--
-- Enum columns use VARCHAR + CHECK constraints instead of native Postgres ENUM types so the entity
-- mapping (@Enumerated(STRING)) stays compatible with both H2 (test schemas) and Postgres.

CREATE TABLE ia_governance_alerts (
    id UUID PRIMARY KEY,
    recipient_id UUID NOT NULL,
    recipient_type VARCHAR(20) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    course_id UUID NOT NULL,
    deviation_metric DOUBLE PRECISION,
    severity VARCHAR(20) NOT NULL,
    target_url VARCHAR(2048) NOT NULL,
    event_date TIMESTAMP WITH TIME ZONE NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    read_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- eventId of the consumed event that produced the alert; null for alerts raised by the
    -- preventive job, which is driven by a schedule and not by an event.
    source_event_id UUID,
    CONSTRAINT chk_ia_governance_alerts_recipient_type
        CHECK (recipient_type IN ('DOCENTE', 'ADMIN')),
    CONSTRAINT chk_ia_governance_alerts_event_type
        CHECK (event_type IN ('CURSO_SIN_CALIBRACION', 'DESVIO_RECALIBRACION')),
    CONSTRAINT chk_ia_governance_alerts_severity
        CHECK (severity IN ('ADVERTENCIA', 'CRITICA')),
    -- A deviation alert must always carry the measured deviation; preventive alerts never do.
    CONSTRAINT chk_ia_governance_alerts_deviation_required
        CHECK (event_type <> 'DESVIO_RECALIBRACION' OR deviation_metric IS NOT NULL),
    CONSTRAINT chk_ia_governance_alerts_deviation_non_negative
        CHECK (deviation_metric IS NULL OR deviation_metric >= 0)
);

-- Feed of a single recipient (docente or admin), newest unread first.
CREATE INDEX idx_ia_governance_alerts_recipient_unread
    ON ia_governance_alerts (recipient_id, is_read, created_at DESC);

-- Global view by course, used by the ADMIN console.
CREATE INDEX idx_ia_governance_alerts_course
    ON ia_governance_alerts (course_id, created_at DESC);

-- Deduplication of the preventive alert: the daily job runs every morning while the course stays
-- in the window, but each (course, recipient, severity) pair must be notified only once. The
-- 48-hour critical notice is a different severity, so it is a new row. Deviation alerts are
-- excluded because a course can legitimately deviate more than once over time; their idempotency
-- is handled by the consumed event id.
CREATE UNIQUE INDEX uk_ia_governance_alerts_preventive
    ON ia_governance_alerts (course_id, recipient_id, severity)
    WHERE event_type = 'CURSO_SIN_CALIBRACION';

-- Idempotency of the event-driven path. Kafka delivers at least once, so a rebalance can replay a
-- calibration incident; without this, the docente would get the same critical alert twice. Alerts
-- with no source event (the preventive job) are excluded, since they have nothing to deduplicate on.
CREATE UNIQUE INDEX uk_ia_governance_alerts_source_event
    ON ia_governance_alerts (source_event_id, recipient_id)
    WHERE source_event_id IS NOT NULL;

CREATE TABLE course_ia_calibration (
    course_id UUID PRIMARY KEY,
    status VARCHAR(20) NOT NULL,
    last_deviation_score DOUBLE PRECISION,
    approved_at TIMESTAMP WITH TIME ZONE,
    approved_by_docente_id UUID,
    course_status VARCHAR(20) NOT NULL,
    starts_at TIMESTAMP WITH TIME ZONE,
    titular_docente_id UUID,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_course_ia_calibration_status
        CHECK (status IN ('NO_CALIBRADA', 'EN_PROCESO', 'APROBADA')),
    CONSTRAINT chk_course_ia_calibration_course_status
        CHECK (course_status IN ('DRAFT', 'ACTIVE', 'CLOSED')),
    -- An approved calibration always records who approved it and when.
    CONSTRAINT chk_course_ia_calibration_approval_data
        CHECK (status <> 'APROBADA' OR (approved_at IS NOT NULL AND approved_by_docente_id IS NOT NULL)),
    CONSTRAINT chk_course_ia_calibration_deviation_non_negative
        CHECK (last_deviation_score IS NULL OR last_deviation_score >= 0)
);

-- Drives the daily preventive scan: draft courses ordered by start date.
CREATE INDEX idx_course_ia_calibration_draft_start
    ON course_ia_calibration (course_status, starts_at);
