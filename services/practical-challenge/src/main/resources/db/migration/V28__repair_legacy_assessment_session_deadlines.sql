-- Legacy rows received a far-future placeholder during the V21 backfill.
-- Preserve their audit history but revoke active sessions so they cannot gain
-- an artificial, effectively limitless renewal cap.
UPDATE assessment_sessions
SET state = 'EXPIRED',
    active_attempt_id = NULL,
    ended_at = COALESCE(ended_at, now()),
    end_reason = 'EXPIRED',
    end_note = NULL
WHERE state = 'ACTIVE'
  AND total_deadline_at >= TIMESTAMPTZ '9999-12-31 00:00:00+00';
