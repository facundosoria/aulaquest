-- Existing rewards remain unchanged; future closures inspect the historical approvals.
ALTER TABLE attempt ADD COLUMN rewards_suppressed BOOLEAN NOT NULL DEFAULT FALSE;
