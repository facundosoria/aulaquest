-- Retain each evaluator event while separating effective results from audit-only evidence.
-- Existing rows remain accepted; terminal precedence is resolved by the application projection.
ALTER TABLE llm_corrections
    ADD COLUMN disposition varchar(255) NOT NULL DEFAULT 'APPLIED';

ALTER TABLE llm_corrections
    ADD CONSTRAINT ck_llm_result_disposition CHECK (disposition IN ('APPLIED', 'HISTORICAL', 'CONFLICT'));

CREATE INDEX idx_llm_corrections_effective
    ON llm_corrections (attempt_id, disposition, status, response_datetime DESC);
