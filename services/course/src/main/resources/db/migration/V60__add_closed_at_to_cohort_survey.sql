-- ============================================================================
-- V60: Add closed_at to cohort_survey for formal survey closure
-- ============================================================================

ALTER TABLE cohort_survey ADD COLUMN closed_at TIMESTAMP;

CREATE INDEX idx_cohort_survey_closed_at ON cohort_survey (closed_at);
