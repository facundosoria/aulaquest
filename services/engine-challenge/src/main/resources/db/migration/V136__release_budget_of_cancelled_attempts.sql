-- A cancellation returns the attempt to the student: it never produced a verdict, so it must not
-- spend one of their series. New cancellations persist `counts_toward_budget = FALSE` and
-- `staff_annulled = TRUE` from `AttemptExceptionalClosure.closeAsCancelled`.
--
-- It releases every historical `FAILED` + `CANCELLED` row, not only deliberate staff annulments:
-- before 8b569922e a stale synchronous provisioning cancellation also kept
-- `counts_toward_budget = NULL/TRUE`, so that column cannot distinguish a timeout from a staff
-- annulment. `staff_annulled` is authoritative from this migration onward, when
-- `AttemptExceptionalClosure.closeAsCancelled` writes it.
--
-- Running out of time and abandoning an attempt are recorded with other closure reasons, so they
-- keep consuming the budget. Safe to rerun: the column is added only when missing and the backfill
-- only releases rows that still count toward the budget.
--
-- Rollout: the challenge_progress rows persisted for historical annulments are not rewritten here;
-- they are recalculated on the next attempt event or on a progress read that refreshes the
-- projection. A populated database needs a projection rebuild before the new NOT_STARTED state is
-- visible.
ALTER TABLE attempt
    ADD COLUMN IF NOT EXISTS staff_annulled BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE attempt
SET counts_toward_budget = FALSE
WHERE status = 'FAILED'
  AND closure_reason = 'CANCELLED'
  AND (counts_toward_budget IS NULL OR counts_toward_budget = TRUE);
