DROP INDEX uq_copy_operation_requester_key;
CREATE UNIQUE INDEX uq_copy_operation_requester_key
    ON challenge_copy_operation (organization_id, requester_id, idempotency_key);
