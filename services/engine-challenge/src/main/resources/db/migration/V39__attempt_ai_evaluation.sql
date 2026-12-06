-- Durable reception of the deferred Tema 07 AI usage evaluation forwarded by Tema 05.
-- One row per original Tema 07 event identity; the attempt's effective AI state derives
-- from its rows, with any terminal row winning over pending ones. Never edit this file;
-- add a new migration for corrections.
CREATE TABLE attempt_ai_evaluation (
    source_event_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    source_event_type VARCHAR(40) NOT NULL,
    score INTEGER CHECK (score IS NULL OR (score >= 0 AND score <= 100)),
    rubric_version_id UUID,
    course_cohort_id UUID NOT NULL,
    learner_id UUID NOT NULL,
    occurred_at TIMESTAMP,
    received_at TIMESTAMP NOT NULL DEFAULT now(),
    reason TEXT,
    retry_from TIMESTAMP,
    attempt_count INTEGER
);
CREATE INDEX idx_attempt_ai_evaluation_attempt_id ON attempt_ai_evaluation (attempt_id);

-- Marks attempts whose technical correction is stored while the AI evaluation is still
-- pending. Those attempts stay SUBMITTED with their academic result until a terminal AI
-- fact arrives or the correction deadline neutralizes the wait.
ALTER TABLE attempt ADD COLUMN ai_evaluation_pending BOOLEAN NOT NULL DEFAULT FALSE;

-- Remembers the corrector-reported LLM complexity of a pending attempt so the deferred
-- reward finalization resolves the same base XP the immediate path would have used.
ALTER TABLE attempt ADD COLUMN correction_complexity TEXT;
