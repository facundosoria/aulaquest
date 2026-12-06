CREATE TABLE challenge_creation_idempotency (
    organization_id UUID NOT NULL,
    author_id UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    challenge_id UUID,
    response_body TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_challenge_creation_idempotency PRIMARY KEY (organization_id, author_id, idempotency_key)
);

CREATE INDEX ix_challenge_creation_idempotency_created_at
    ON challenge_creation_idempotency (created_at);
