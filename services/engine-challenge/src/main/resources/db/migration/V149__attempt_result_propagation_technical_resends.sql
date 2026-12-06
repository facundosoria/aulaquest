-- Counts how many times a rectified result was published again after Accounting answered
-- TECHNICAL_FAILURE, so the automatic resend stops after a bounded number of tries.
ALTER TABLE attempt_result_propagation
    ADD COLUMN technical_resends INTEGER NOT NULL DEFAULT 0;
