-- V190 tutor hint step: the current step of the progressive hint ladder of the tutor conversation
-- (1 idea, 2 strategy, 3 pseudocode, 4 skeleton with gaps). A tutor conversation is one per attempt
-- (attempts.llm_conversation_id), so the step lives next to it. tutor_hint_step_since is the moment the
-- current step was reached and drives the time-based unlock.

ALTER TABLE attempts ADD COLUMN tutor_hint_step integer NOT NULL DEFAULT 1;
ALTER TABLE attempts ADD COLUMN tutor_hint_step_since timestamp(6) with time zone;
