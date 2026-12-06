-- The internal correction of an LLM-graded attempt stores sandbox evidence but is not the
-- student's or the Motor's grade. Additive: every existing row keeps the previous behaviour.
ALTER TABLE engine_corrections ADD COLUMN evidence_only boolean NOT NULL DEFAULT false;
CREATE INDEX idx_correction_evidence_only ON engine_corrections (attempt_id, evidence_only);
