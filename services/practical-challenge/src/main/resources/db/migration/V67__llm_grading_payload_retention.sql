-- Explicit finality starts retention. Existing and pending work stays protected.
ALTER TABLE llm_grading_inferences ADD COLUMN correction_finalized_at timestamp with time zone;
ALTER TABLE llm_grading_inferences ADD COLUMN retention_hold boolean NOT NULL DEFAULT false;
ALTER TABLE llm_grading_inferences ADD COLUMN payload_erased_at timestamp with time zone;
ALTER TABLE llm_grading_inferences ALTER COLUMN input_snapshot DROP NOT NULL;
ALTER TABLE llm_grading_inferences ALTER COLUMN system_instructions DROP NOT NULL;
ALTER TABLE llm_grading_inferences ALTER COLUMN prompt_input_json DROP NOT NULL;
ALTER TABLE llm_grading_inferences ALTER COLUMN output_schema_json DROP NOT NULL;
ALTER TABLE llm_grading_inferences DROP CONSTRAINT ck_llm_inference_completed;
ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_inference_completed CHECK
    (state <> 'COMPLETED' OR outcome_snapshot IS NOT NULL OR payload_erased_at IS NOT NULL);
ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_inference_payload_retention CHECK
    ((payload_erased_at IS NULL AND input_snapshot IS NOT NULL AND system_instructions IS NOT NULL
        AND prompt_input_json IS NOT NULL AND output_schema_json IS NOT NULL)
     OR (payload_erased_at IS NOT NULL AND correction_finalized_at IS NOT NULL
        AND retention_hold = false AND state IN ('COMPLETED', 'REJECTED')
        AND input_snapshot IS NULL AND system_instructions IS NULL AND prompt_input_json IS NULL
        AND output_schema_json IS NULL AND outcome_snapshot IS NULL));
CREATE INDEX idx_llm_inference_retention ON llm_grading_inferences
    (payload_erased_at, retention_hold, correction_finalized_at);
