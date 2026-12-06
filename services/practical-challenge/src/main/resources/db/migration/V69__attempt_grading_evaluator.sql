-- Evaluator selection is explicit and separate from rubric content and environment mode.
-- Existing rows keep the internal evaluator: configuring a rubric never activated LLM grading.
ALTER TABLE practical_challenges ADD COLUMN grading_evaluator varchar(16) NOT NULL DEFAULT 'INTERNAL';
ALTER TABLE practical_challenges ADD CONSTRAINT ck_challenge_grading_evaluator
    CHECK (grading_evaluator IN ('INTERNAL', 'LLM'));
ALTER TABLE practical_challenges ADD CONSTRAINT ck_challenge_llm_evaluator_rubric
    CHECK (grading_evaluator = 'INTERNAL' OR llm_grading_version_id IS NOT NULL);

ALTER TABLE attempts ADD COLUMN grading_evaluator varchar(16) NOT NULL DEFAULT 'INTERNAL';
ALTER TABLE attempts ADD CONSTRAINT ck_attempt_grading_evaluator
    CHECK (grading_evaluator IN ('INTERNAL', 'LLM'));
ALTER TABLE attempts ADD CONSTRAINT ck_attempt_llm_evaluator_rubric
    CHECK (grading_evaluator = 'INTERNAL' OR llm_grading_version_id IS NOT NULL);
