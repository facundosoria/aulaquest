-- Correlates authoritative Accounting life outcomes with initial closures, grade rectifications, and reversals.
ALTER TABLE attempt_liquidation_confirmation
    ADD COLUMN life_delta INTEGER,
    ADD COLUMN life_reason VARCHAR(64),
    ADD COLUMN outcome_version INTEGER;

ALTER TABLE attempt_result_propagation
    ADD COLUMN net_life_delta INTEGER,
    ADD COLUMN life_reason VARCHAR(64),
    ADD COLUMN outcome_version INTEGER;

ALTER TABLE attempt_reversal
    ADD COLUMN result_revision INTEGER,
    ADD COLUMN life_delta INTEGER,
    ADD COLUMN net_life_delta INTEGER,
    ADD COLUMN life_reason VARCHAR(64),
    ADD COLUMN outcome_version INTEGER;
