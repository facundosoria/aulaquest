-- Criterion scoring guidance and feedback language reported with CHALLENGE_CORRECTED:
-- nullable for legacy rows and criteria evaluated without guidance or language.
ALTER TABLE attempt_criterion_score
    ADD COLUMN scoring_guidance  TEXT,
    ADD COLUMN feedback_language VARCHAR(16);
