-- A run-level cause (ALL_NOT_APPLICABLE, GRADE_NOT_REPRESENTABLE) that sends the run to a teacher is durable.
ALTER TABLE grading_plan_runs ADD COLUMN review_reason varchar(32);

-- A deterministic criterion with nothing to measure in the submission leaves the calculation instead
-- of blocking the run. The item state set gains NOT_APPLICABLE; every prior state is retained.
-- The score and claim checks already require a null score and no claim outside EVALUATED / RUNNING.
ALTER TABLE grading_plan_run_items
    DROP CONSTRAINT grading_plan_run_items_state_check;

ALTER TABLE grading_plan_run_items
    ADD CONSTRAINT grading_plan_run_items_state_check
    CHECK (state IN ('WAITING_TIER','READY','RUNNING','WAITING_EXTERNAL',
        'RETRY_WAIT','EVALUATED','REVIEW_REQUIRED','CANCELLED','NOT_APPLICABLE'));
