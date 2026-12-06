CREATE INDEX idx_attempt_pending_practical_abort ON attempt (practical_abort_requested_at, id)
    WHERE deleted_at IS NULL AND status = 'FAILED' AND closure_reason = 'CANCELLED'
      AND practical_abort_requested_at IS NOT NULL AND practical_abort_confirmed_at IS NULL;
