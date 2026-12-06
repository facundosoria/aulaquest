-- Issue #180: Idempotency-Key for POST /items and POST /contents, so the course import can retry safely.
--
-- One row per (organization, caller, endpoint, key). The row is inserted before the resource is created and in
-- the same transaction, so a concurrent request with the same key waits on the primary key and, once the first
-- one commits, replays its response. If the creation fails, the row goes away with it and the key is free again.
--
-- This is not the origin of an AI generated item (generation_request_id, position): that one keeps its own
-- semantics and unique index.
--
-- The app user's privileges come from ALTER DEFAULT PRIVILEGES (V2), without DELETE (HU20).
CREATE TABLE teoricos.request_idempotency (
    organization_id     UUID         NOT NULL,
    principal_id        VARCHAR(64)  NOT NULL,
    operation           VARCHAR(32)  NOT NULL,
    idempotency_key     VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64)  NOT NULL,
    response_status     INT,
    response_body       JSONB,
    created_at          TIMESTAMPTZ  NOT NULL,
    deleted_at          TIMESTAMPTZ,
    CONSTRAINT pk_request_idempotency PRIMARY KEY (organization_id, principal_id, operation, idempotency_key),
    CONSTRAINT ck_request_idempotency_operation CHECK (operation IN ('ITEM_CREATE', 'CONTENT_COMPOSE')),
    CONSTRAINT ck_request_idempotency_response CHECK (
        (response_status IS NULL AND response_body IS NULL)
        OR (response_status BETWEEN 200 AND 299 AND response_body IS NOT NULL))
);
