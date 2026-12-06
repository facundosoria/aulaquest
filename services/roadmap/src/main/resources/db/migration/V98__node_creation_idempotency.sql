-- #413: POST /sections/{sectionId}/nodes accepts an optional Idempotency-Key.
-- One row per (organization, author, key) claims the key, keeps the digest of the
-- request it came with (section included) and the original response, so a retry
-- replays it and a different request with the same key is rejected with 409.
-- There is deliberately no uniqueness on (roadmap, challenge_id): the same
-- challenge may still be placed in several nodes.
CREATE TABLE node_creation_idempotency (
    organization_id     UUID                     NOT NULL,
    author_id           UUID                     NOT NULL,
    idempotency_key     VARCHAR(128)             NOT NULL,
    request_fingerprint VARCHAR(64)              NOT NULL,
    section_id          UUID                     NOT NULL,
    node_id             UUID,
    response_body       TEXT,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_node_creation_idempotency PRIMARY KEY (organization_id, author_id, idempotency_key)
);
