-- Reuse the inference ledger without repinning attempts or inventing generations.
ALTER TABLE grading_plan_runs ADD CONSTRAINT uq_plan_inference_run
    UNIQUE (run_id, plan_version_id, attempt_id, execution_id, submitted_sha);
ALTER TABLE grading_plan_run_items ADD CONSTRAINT uq_plan_inference_operation
    UNIQUE (operation_id, run_id, plan_version_id, item_id);
ALTER TABLE grading_plan_llm_projections ADD CONSTRAINT uq_plan_inference_projection
    UNIQUE (plan_version_id, item_id, llm_grading_version_id);

ALTER TABLE llm_grading_inferences ADD COLUMN plan_run_id uuid;
ALTER TABLE llm_grading_inferences ADD COLUMN plan_version_id uuid;
ALTER TABLE llm_grading_inferences ADD COLUMN plan_item_id varchar(64);
ALTER TABLE llm_grading_inferences ADD COLUMN plan_operation_id uuid;

-- Old writers omit plan columns and retain the original FK automatically.
ALTER TABLE llm_grading_inferences ADD COLUMN legacy_rubric_version_id uuid
    GENERATED ALWAYS AS (CASE WHEN plan_operation_id IS NULL THEN llm_grading_version_id ELSE NULL END) STORED;
ALTER TABLE llm_grading_inferences DROP CONSTRAINT fk_llm_inference_attempt;
ALTER TABLE llm_grading_inferences ADD CONSTRAINT fk_llm_inference_attempt
    FOREIGN KEY (attempt_id, practical_challenge_id, legacy_rubric_version_id)
    REFERENCES attempts (attempt_id, practical_challenge_id, llm_grading_version_id);
ALTER TABLE llm_grading_inferences ADD CONSTRAINT fk_llm_inference_challenge
    FOREIGN KEY (attempt_id, practical_challenge_id)
    REFERENCES attempts (attempt_id, practical_challenge_id);

ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_inference_plan_owner CHECK (
    (plan_operation_id IS NULL AND plan_run_id IS NULL AND plan_version_id IS NULL AND plan_item_id IS NULL)
    OR (plan_operation_id IS NOT NULL AND plan_run_id IS NOT NULL AND plan_version_id IS NOT NULL
        AND plan_item_id IS NOT NULL AND inference_id = plan_operation_id AND generation = 1));
ALTER TABLE llm_grading_inferences ADD CONSTRAINT fk_llm_inference_plan_run
    FOREIGN KEY (plan_run_id, plan_version_id, attempt_id, execution_id, submitted_sha)
    REFERENCES grading_plan_runs (run_id, plan_version_id, attempt_id, execution_id, submitted_sha);
ALTER TABLE llm_grading_inferences ADD CONSTRAINT fk_llm_inference_plan_item
    FOREIGN KEY (plan_operation_id, plan_run_id, plan_version_id, plan_item_id)
    REFERENCES grading_plan_run_items (operation_id, run_id, plan_version_id, item_id);
ALTER TABLE llm_grading_inferences ADD CONSTRAINT fk_llm_inference_plan_projection
    FOREIGN KEY (plan_version_id, plan_item_id, llm_grading_version_id)
    REFERENCES grading_plan_llm_projections (plan_version_id, item_id, llm_grading_version_id);

ALTER TABLE llm_grading_inferences DROP CONSTRAINT uq_llm_inference_generation;
CREATE UNIQUE INDEX uq_llm_legacy_inference_generation ON llm_grading_inferences (attempt_id, generation)
    WHERE plan_operation_id IS NULL;
ALTER TABLE llm_grading_inferences ADD CONSTRAINT uq_llm_plan_operation UNIQUE (plan_operation_id);
