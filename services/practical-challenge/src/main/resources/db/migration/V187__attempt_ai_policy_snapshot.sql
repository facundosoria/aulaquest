-- V187 attempt ai_policy / attempt_mode snapshot: the effective 4-value AI policy
-- (NONE < SOCRATIC_TUTOR < ASSISTED < AGENT) and the mode (PRACTICE | ASSESSMENT) the Engine
-- froze when the attempt opened. Both are immutable; the application never updates them.
--
-- Existing attempts predate the policy, so they keep the behaviour they had: SOCRATIC_TUTOR where
-- llm_allowed is true, NONE otherwise, and PRACTICE. Same technique as V65: backfill first, then the
-- permanent default fails closed for any writer that omits the column.

ALTER TABLE attempts ADD COLUMN ai_policy varchar(16) NOT NULL DEFAULT 'NONE';
ALTER TABLE attempts ADD COLUMN attempt_mode varchar(16) NOT NULL DEFAULT 'PRACTICE';

UPDATE attempts SET ai_policy = 'SOCRATIC_TUTOR' WHERE llm_allowed = true;

ALTER TABLE attempts ALTER COLUMN ai_policy SET DEFAULT 'NONE';
