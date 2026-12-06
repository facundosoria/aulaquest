-- A timeout submission is provisional until the content service confirms its timestamp.
ALTER TABLE attempt ADD COLUMN finalization_pending BOOLEAN NOT NULL DEFAULT FALSE;

-- Recover unfinished timeout submissions written before this marker existed.
UPDATE attempt a
SET finalization_pending = TRUE
WHERE a.status = 'SUBMITTED'
  AND a.submitted_at = a.expires_at
  AND a.is_late = TRUE
  AND a.deleted_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM attempt_result r WHERE r.attempt_id = a.id)
  AND NOT EXISTS (
      SELECT 1 FROM practical_attempt_event_receipt receipt
      WHERE receipt.attempt_id = a.id AND receipt.event_type = 'ATTEMPT_FINALIZED'
  );
