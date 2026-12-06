-- Local coordinator storage only. No historical pins or productive plan starts are created.
ALTER TABLE attempts ADD CONSTRAINT uq_attempt_grading_plan_owner UNIQUE (attempt_id, practical_challenge_id);

CREATE TABLE grading_plan_attempt_pins (
    attempt_id varchar(36) PRIMARY KEY,
    challenge_id varchar(36) NOT NULL,
    plan_version_id uuid NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_grading_plan_pin UNIQUE (attempt_id, plan_version_id),
    CONSTRAINT fk_grading_pin_attempt FOREIGN KEY (attempt_id, challenge_id)
        REFERENCES attempts (attempt_id, practical_challenge_id),
    CONSTRAINT fk_grading_pin_version FOREIGN KEY (plan_version_id, challenge_id)
        REFERENCES grading_plan_versions (plan_version_id, challenge_id)
);

CREATE TABLE grading_plan_runs (
    run_id uuid PRIMARY KEY,
    attempt_id varchar(36) NOT NULL,
    plan_version_id uuid NOT NULL,
    execution_id uuid NOT NULL,
    submitted_sha varchar(40) NOT NULL CHECK (length(submitted_sha) = 40),
    state varchar(32) NOT NULL CHECK (state IN ('WAITING','RUNNING','REVIEW_REQUIRED','READY_TO_PUBLISH',
        'PUBLISHED','SUPERSEDED_BY_TEACHER','CANCELLED')),
    next_action_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    lock_version bigint NOT NULL DEFAULT 0,
    CONSTRAINT uq_grading_plan_run_attempt UNIQUE (attempt_id),
    CONSTRAINT uq_grading_plan_run_version UNIQUE (run_id, plan_version_id),
    CONSTRAINT fk_grading_run_pin FOREIGN KEY (attempt_id, plan_version_id)
        REFERENCES grading_plan_attempt_pins (attempt_id, plan_version_id),
    CONSTRAINT fk_grading_run_execution FOREIGN KEY (execution_id, attempt_id)
        REFERENCES executions (execution_id, attempt_id)
);

CREATE TABLE grading_plan_run_items (
    operation_id uuid PRIMARY KEY,
    run_id uuid NOT NULL,
    plan_version_id uuid NOT NULL,
    item_id varchar(64) NOT NULL,
    state varchar(24) NOT NULL CHECK (state IN ('WAITING_TIER','READY','RUNNING','WAITING_EXTERNAL',
        'RETRY_WAIT','EVALUATED','REVIEW_REQUIRED','CANCELLED')),
    score numeric(20,12),
    claim_token uuid,
    claimed_until timestamp with time zone,
    next_action_at timestamp with time zone,
    reason varchar(32),
    CONSTRAINT uq_grading_plan_run_item UNIQUE (run_id,item_id),
    CONSTRAINT fk_grading_run_item_run FOREIGN KEY (run_id,plan_version_id)
        REFERENCES grading_plan_runs (run_id,plan_version_id),
    CONSTRAINT fk_grading_run_item_original FOREIGN KEY (plan_version_id,item_id)
        REFERENCES grading_plan_items (plan_version_id,item_id),
    CONSTRAINT ck_grading_run_item_score CHECK
        ((state='EVALUATED' AND score IS NOT NULL AND score BETWEEN 0 AND 100)
         OR (state<>'EVALUATED' AND score IS NULL)),
    CONSTRAINT ck_grading_run_item_claim CHECK
        ((state='RUNNING' AND claim_token IS NOT NULL AND claimed_until IS NOT NULL)
         OR (state<>'RUNNING' AND claim_token IS NULL AND claimed_until IS NULL))
);
CREATE INDEX idx_grading_plan_run_due ON grading_plan_runs (state,next_action_at);
