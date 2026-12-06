-- Attempt counter of one plan inference. A rejected attempt that can still succeed is reset in place and sent
-- again under a new wire identity; the ledger identity (inference_id = plan_operation_id) never changes.
ALTER TABLE llm_grading_inferences ADD COLUMN attempt_no integer NOT NULL DEFAULT 1;
ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_inference_attempt_no CHECK (attempt_no >= 1);
