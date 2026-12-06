-- Absence remains legacy: no historical criterion check or verdict is invented.
ALTER TABLE attempt ADD COLUMN required_minimums_met boolean;
ALTER TABLE practical_attempt_event_receipt ADD COLUMN required_minimums_met boolean;
ALTER TABLE practical_attempt_event_receipt ADD CONSTRAINT ck_receipt_required_minimums
    CHECK (required_minimums_met IS NULL
        OR (correction_status IS NOT NULL AND correction_status = 'COMPLETED'));
