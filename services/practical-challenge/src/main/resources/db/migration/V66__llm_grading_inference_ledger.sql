-- Additive ledger only. No inference is scheduled and no legacy attempt is backfilled.
ALTER TABLE attempts ADD CONSTRAINT uq_attempt_llm_inference_owner
    UNIQUE (attempt_id, practical_challenge_id, llm_grading_version_id);
ALTER TABLE executions ADD CONSTRAINT uq_execution_llm_inference_owner UNIQUE (execution_id, attempt_id);

CREATE TABLE llm_grading_inferences (
    inference_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL,
    practical_challenge_id varchar(36) NOT NULL,
    llm_grading_version_id uuid NOT NULL,
    execution_id uuid NOT NULL,
    generation integer NOT NULL DEFAULT 1 CHECK (generation > 0),
    submitted_sha varchar(40) NOT NULL CHECK (length(submitted_sha) = 40),
    sandbox_execution_id varchar(128) NOT NULL,
    payload_hash varchar(64) NOT NULL CHECK (length(payload_hash) = 64),
    input_snapshot text NOT NULL,
    prompt_template_version varchar(128) NOT NULL,
    system_instructions text NOT NULL,
    prompt_input_json text NOT NULL,
    output_schema_json text NOT NULL,
    state varchar(24) NOT NULL CHECK (state IN
        ('PREPARED', 'DISPATCHING', 'NOT_DISPATCHED', 'UNKNOWN', 'COMPLETED', 'REJECTED', 'CANCELLED')),
    dispatch_token uuid,
    dispatch_count integer NOT NULL DEFAULT 0 CHECK (dispatch_count >= 0),
    outcome_snapshot text,
    outcome_code varchar(32),
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_llm_inference_generation UNIQUE (attempt_id, generation),
    CONSTRAINT fk_llm_inference_attempt FOREIGN KEY (attempt_id, practical_challenge_id, llm_grading_version_id)
        REFERENCES attempts (attempt_id, practical_challenge_id, llm_grading_version_id),
    CONSTRAINT fk_llm_inference_execution FOREIGN KEY (execution_id, attempt_id)
        REFERENCES executions (execution_id, attempt_id),
    CONSTRAINT ck_llm_inference_claim CHECK
        ((dispatch_count = 0 AND dispatch_token IS NULL AND state IN ('PREPARED', 'CANCELLED'))
         OR (dispatch_count > 0 AND dispatch_token IS NOT NULL AND state <> 'PREPARED')),
    CONSTRAINT ck_llm_inference_completed CHECK (state <> 'COMPLETED' OR outcome_snapshot IS NOT NULL),
    CONSTRAINT ck_llm_inference_rejected CHECK (state <> 'REJECTED' OR outcome_code IS NOT NULL),
    CONSTRAINT ck_llm_inference_outcome CHECK
        (outcome_snapshot IS NULL OR state IN ('COMPLETED', 'CANCELLED'))
);
CREATE INDEX idx_llm_inference_state ON llm_grading_inferences (state, updated_at);
