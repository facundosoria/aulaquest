-- V75 authoring copilot operations: the professor's durable intent to ask the LLM for a change set
-- and the proposal delivered for review.
--
-- Prácticos persists the operation before calling the LLM, so a Gateway or LLM outage never loses the
-- professor's instruction. The row keeps the exact snapshot and manifest hash sent to the LLM: the
-- returned change set is validated against them and the local review never re-reads Git. Accepting a
-- proposal does not write Git; only the existing template save does.
--
-- authoring_proposals holds one row per operation. Its change_set is the validated schema v1 document
-- returned by LLM; content_sha256 is the hash of the canonical bytes that were validated.

CREATE TABLE authoring_operations (
    id                      varchar(36)  PRIMARY KEY,
    challenge_id            varchar(36)  NOT NULL,
    teacher_id              varchar(64)  NOT NULL,
    course_cohort_id        varchar(36)  NOT NULL,
    idempotency_key         varchar(200) NOT NULL,
    payload_sha256          varchar(64)  NOT NULL,
    base_revision           varchar(64)  NOT NULL,
    snapshot_sha256         varchar(64)  NOT NULL,
    instruction             text         NOT NULL,
    snapshot                jsonb        NOT NULL,
    status                  varchar(20)  NOT NULL CHECK (status IN
        ('PENDING_DISPATCH', 'ACCEPTED', 'GENERATING', 'READY', 'FAILED', 'EXPIRED', 'CANCELLED')),
    remote_request_id       varchar(64),
    dispatch_attempts       integer      NOT NULL DEFAULT 0,
    dispatch_claim_token    varchar(36),
    dispatch_claimed_until  timestamptz,
    next_dispatch_at        timestamptz  NOT NULL,
    next_poll_at            timestamptz,
    poll_claim_token        varchar(36),
    poll_claimed_until      timestamptz,
    expires_at              timestamptz  NOT NULL,
    error_code              varchar(64),
    request_id              varchar(200) NOT NULL,
    traceparent             varchar(64)  NOT NULL,
    created_at              timestamptz  NOT NULL,
    updated_at              timestamptz  NOT NULL,
    CONSTRAINT ux_authoring_operations_idempotency
        UNIQUE (teacher_id, challenge_id, idempotency_key)
);

-- Claim of the durable dispatcher: only PENDING_DISPATCH rows whose lease is free are handed to a worker.
CREATE INDEX ix_authoring_operations_dispatch
    ON authoring_operations (status, next_dispatch_at, dispatch_claimed_until);

-- Limits and polling are always scoped to one professor and one challenge.
CREATE INDEX ix_authoring_operations_owner
    ON authoring_operations (teacher_id, challenge_id, status);

CREATE INDEX ix_authoring_operations_poll
    ON authoring_operations (status, next_poll_at);

CREATE TABLE authoring_proposals (
    id                  varchar(36)  PRIMARY KEY,
    operation_id        varchar(36)  NOT NULL,
    challenge_id        varchar(36)  NOT NULL,
    teacher_id          varchar(64)  NOT NULL,
    base_revision       varchar(64)  NOT NULL,
    snapshot_sha256     varchar(64)  NOT NULL,
    change_set          jsonb        NOT NULL,
    content_sha256      varchar(64)  NOT NULL,
    status              varchar(20)  NOT NULL CHECK (status IN
        ('PENDING_REVIEW', 'ACCEPTED', 'REJECTED', 'STALE', 'EXPIRED')),
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    expires_at          timestamptz  NOT NULL,
    decided_at          timestamptz,
    CONSTRAINT ux_authoring_proposals_operation_id UNIQUE (operation_id),
    CONSTRAINT fk_authoring_proposals_operation FOREIGN KEY (operation_id)
        REFERENCES authoring_operations (id)
);

CREATE INDEX ix_authoring_proposals_owner
    ON authoring_proposals (teacher_id, challenge_id, status);

CREATE INDEX ix_authoring_proposals_expiry
    ON authoring_proposals (status, expires_at);
