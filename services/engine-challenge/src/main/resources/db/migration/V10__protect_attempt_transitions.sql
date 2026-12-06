-- Serialize attempt lifecycle changes and enforce one correction result per attempt.
ALTER TABLE attempt ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE attempt_result
    ADD CONSTRAINT uq_attempt_result_attempt_id UNIQUE (attempt_id);
