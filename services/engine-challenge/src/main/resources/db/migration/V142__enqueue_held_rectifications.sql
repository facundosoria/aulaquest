-- Replace the removed publication sweep without abandoning its persisted work.
-- An expired partial grade references the aborted closure; older purged identities remain null.
UPDATE attempt_result_propagation p
SET closure_event_id = (
    SELECT e.id FROM outbox_event e
    WHERE e.aggregate_id = p.attempt_id
      AND e.event_type IN ('CHALLENGE_COMPLETED', 'CHALLENGE_ABORTED')
    ORDER BY e.created_at LIMIT 1
)
WHERE p.status = 'HELD' AND p.closure_event_id IS NULL;

UPDATE attempt_result_propagation
SET payload = jsonb_set(payload::jsonb, '{closure_event_id}', to_jsonb(closure_event_id::text))::text
WHERE status = 'HELD' AND closure_event_id IS NOT NULL;

-- Publish now what the sweep would have released: HELD with a confirmed closure, and
-- AWAITING_SETTLEMENT with a confirmation received after its ATTEMPT_NOT_SETTLED.
UPDATE attempt_result_propagation p SET status = 'V133_PUBLISH'
WHERE (p.status = 'HELD' AND EXISTS (
        SELECT 1 FROM attempt_liquidation_confirmation c WHERE c.closure_event_id = p.closure_event_id))
   OR (p.status = 'AWAITING_SETTLEMENT' AND EXISTS (
        SELECT 1 FROM attempt_liquidation_confirmation c
        WHERE c.closure_event_id = p.closure_event_id AND c.received_at > p.resolved_at));

-- The propagation id was never a published event_id, so it is a new identity for Accounting.
INSERT INTO outbox_event (id, organization_id, aggregate_type, aggregate_id, message_key,
    event_type, payload, status, created_by, created_at, attempt_count)
SELECT p.id, a.organization_id, 'AttemptRectification', p.attempt_id, a.student_id::text,
    p.event_type, jsonb_build_object(
        'event_id', p.id, 'event_type', p.event_type, 'event_version', 1,
        'timestamp', p.created_at, 'producer', 'tema-03-challenges-service',
        'organization_id', a.organization_id, 'payload', p.payload::jsonb)::text,
    'PENDING', a.student_id, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 0
FROM attempt_result_propagation p JOIN attempt a ON a.id = p.attempt_id
WHERE p.status = 'V133_PUBLISH';

UPDATE attempt_result_propagation
SET event_id = id, released_at = CURRENT_TIMESTAMP, status = 'RELEASED'
WHERE status = 'V133_PUBLISH';

-- An unconfirmed closure keeps the adjustment pending: its next confirmation publishes it in
-- the same transaction (AccountingSettlementRecorder). AWAITING_SETTLEMENT rows keep waiting.
UPDATE attempt_result_propagation SET status = 'AWAITING_SETTLEMENT'
WHERE status = 'HELD' AND closure_event_id IS NOT NULL;

-- HELD rows whose closure could not be recovered stay HELD on purpose: unresolved, for an operator.
