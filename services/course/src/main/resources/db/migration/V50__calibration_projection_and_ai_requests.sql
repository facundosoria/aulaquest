ALTER TABLE course_cohort
    ADD COLUMN calibration_activation_id UUID,
    ADD COLUMN calibration_event_at TIMESTAMPTZ,
    ADD COLUMN calibration_checked_at TIMESTAMPTZ,
    ADD COLUMN ai_requested_at TIMESTAMPTZ,
    ADD COLUMN ai_requested_by UUID;

CREATE INDEX idx_course_cohort_calibration_reconcile
    ON course_cohort (calibration_status, ai_requested_at)
    WHERE is_active = TRUE;

CREATE TABLE processed_llm_event (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
