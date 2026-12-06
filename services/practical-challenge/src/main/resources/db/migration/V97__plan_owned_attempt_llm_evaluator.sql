-- A plan-owned attempt is graded by the model criteria of its own original plan version.
--
-- The plan pin (grading_plan_attempt_pins) is written after the attempt row because it references it,
-- and a CHECK constraint cannot read another table. The durable marker therefore travels in the
-- attempt's own insert. An LLM attempt with neither the legacy rubric nor that marker stays rejected,
-- so the legacy invariant of V69 is preserved.
ALTER TABLE attempts ADD COLUMN plan_owned boolean NOT NULL DEFAULT false;

ALTER TABLE attempts DROP CONSTRAINT ck_attempt_llm_evaluator_rubric;
ALTER TABLE attempts ADD CONSTRAINT ck_attempt_llm_evaluator_rubric
    CHECK (grading_evaluator = 'INTERNAL' OR llm_grading_version_id IS NOT NULL OR plan_owned);
