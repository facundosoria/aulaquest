-- Durable recovery scheduling. Additive only: existing rows keep no scheduled action.
ALTER TABLE llm_grading_inferences ADD COLUMN recovery_action varchar(24);
ALTER TABLE llm_grading_inferences ADD COLUMN recovery_action_at timestamp with time zone;
ALTER TABLE llm_grading_inferences ADD COLUMN teacher_notified_at timestamp with time zone;
ALTER TABLE llm_grading_inferences ADD COLUMN recovery_claim_token uuid;
ALTER TABLE llm_grading_inferences ADD COLUMN recovery_claimed_until timestamp with time zone;

ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_recovery_action
    CHECK (recovery_action IS NULL OR recovery_action IN ('NONE', 'RETRY_DISPATCH', 'RECONCILE', 'NOTIFY_TEACHER'));
CREATE INDEX idx_llm_recovery_due ON llm_grading_inferences (recovery_action_at)
    WHERE recovery_action IS NOT NULL AND recovery_action <> 'NONE';
