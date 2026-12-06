-- V211 an AI item that could not be graded in time waits in the background while a provisional grade is published,
-- and each inference keeps which credential graded it.
ALTER TABLE grading_plan_run_items DROP CONSTRAINT grading_plan_run_items_state_check;
ALTER TABLE grading_plan_run_items ADD CONSTRAINT grading_plan_run_items_state_check
    CHECK (state IN ('WAITING_TIER','READY','RUNNING','WAITING_EXTERNAL',
        'RETRY_WAIT','EVALUATED','REVIEW_REQUIRED','CANCELLED','NOT_APPLICABLE','AI_PENDING'));
ALTER TABLE attempt_grade_adjustments DROP CONSTRAINT ck_attempt_grade_adjustments_origin;
ALTER TABLE attempt_grade_adjustments ADD CONSTRAINT ck_attempt_grade_adjustments_origin CHECK (
    origin IN ('MANUAL', 'RECALCULATION', 'RETEST', 'INTEGRITY', 'AI_COMPLETION')
    AND ((origin = 'RECALCULATION' AND recalculation_id IS NOT NULL)
        OR (origin <> 'RECALCULATION' AND recalculation_id IS NULL)));
ALTER TABLE llm_grading_inferences ADD COLUMN credential_scope varchar(16);
ALTER TABLE llm_grading_inferences ADD COLUMN fallback_reason varchar(32);
ALTER TABLE llm_grading_inferences ADD COLUMN model_id varchar(128);
