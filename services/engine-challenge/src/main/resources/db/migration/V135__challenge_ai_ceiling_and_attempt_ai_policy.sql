-- Levelled AI assistance. The exam ceiling belongs to the challenge version; the node policy the
-- gate reported and the effective policy are frozen in the attempt.
ALTER TABLE challenge_version
    ADD COLUMN assessment_ai_ceiling VARCHAR(16) NULL;

UPDATE challenge_version
SET assessment_ai_ceiling = 'SOCRATIC_TUTOR'
WHERE llm_allowed = TRUE;

ALTER TABLE attempt
    ADD COLUMN node_ai_policy VARCHAR(16) NULL,
    ADD COLUMN ai_policy VARCHAR(16) NULL;
