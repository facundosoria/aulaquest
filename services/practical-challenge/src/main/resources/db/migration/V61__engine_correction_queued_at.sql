-- V61 queued_at: the instant a correction last (re)entered the sweeper's retry queue.
--
-- NULL means the correction was never requeued, so the queue clock is its creation_datetime
-- (nothing changes for the rows that exist). A teacher who requeues a correction that was given up
-- (ERROR / RETRY_EXHAUSTED) sets it to the requeue instant, so the backoff and the maximum age of
-- the new round count from then and not from the original creation, which would give it up again
-- on the very next sweep.

ALTER TABLE engine_corrections ADD COLUMN queued_at timestamp(6) with time zone;
