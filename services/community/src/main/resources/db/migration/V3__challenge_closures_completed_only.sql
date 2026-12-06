-- V3: challenge_closures only keeps CHALLENGE_COMPLETED (D18). V1 and V2 are frozen.
-- ATTEMPT_EXPIRED is an operational notice, not a closure. Nothing reads those rows any
-- more, and each one holds the (user, challenge, cohort) primary key, so a later
-- CHALLENGE_COMPLETED for the same triple would be swallowed by ON CONFLICT DO NOTHING.

DELETE FROM challenge_closures WHERE source_event_type = 'ATTEMPT_EXPIRED';

ALTER TABLE challenge_closures DROP CONSTRAINT ck_closures_source_event_type;
ALTER TABLE challenge_closures
    ADD CONSTRAINT ck_closures_source_event_type CHECK (source_event_type = 'CHALLENGE_COMPLETED');
