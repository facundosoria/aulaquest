-- V86 grade adjustments always reach the Motor through the platform event outbox.
--
-- Until now an adjustment was stored as HELD while app.events.kafka.rectification-enabled was off, and
-- nothing queued it later. Every confirmed adjustment now queues CHALLENGE_GRADE_RECTIFIED in the same
-- transaction, and whether the event left is recorded by its platform_event_outbox row (published_at), so
-- delivery_status, its CHECK and the HELD rows go away (Motor contract v0.3, sections 4.3 and 12).
--
-- The HELD rows are never queued: their previous_quality was computed with the old base (the newest final
-- correction) and may not match the Motor. There are no real users yet, so they are deleted instead of kept
-- as unpublished history.

-- The immutability trigger also rejects DELETE, so it is dropped first and recreated afterwards.
DROP TRIGGER attempt_grade_adjustments_immutable ON attempt_grade_adjustments;

DELETE FROM attempt_grade_adjustments WHERE delivery_status = 'HELD';

-- Dropping the column also drops its CHECK.
ALTER TABLE attempt_grade_adjustments DROP COLUMN delivery_status;

-- The row is now immutable as a whole: no column may change and rows are never deleted.
CREATE OR REPLACE FUNCTION reject_grade_adjustment_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Grade adjustments are immutable' USING ERRCODE = 'check_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER attempt_grade_adjustments_immutable
    BEFORE UPDATE OR DELETE ON attempt_grade_adjustments
    FOR EACH ROW EXECUTE FUNCTION reject_grade_adjustment_mutation();
