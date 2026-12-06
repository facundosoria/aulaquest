-- Durable create/abort identity fence for an attempt that has no row yet.
--
-- The attempts table cannot represent an identity rejected before its challenge is
-- resolved, so an authenticated, organization-bound abort of an absent attempt gets
-- a durable fence before its 200 ABORTED acknowledgement. The row is retained: it is
-- the lock target that serializes creation, an in-flight create and a later abort,
-- including across restarts. Additive new table only; no existing migration is edited.

CREATE TABLE attempt_abort_fences (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    state varchar(16) NOT NULL,
    abort_key varchar(64),
    reason varchar(64),
    detail varchar(500),
    aborted_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uq_attempt_abort_fence UNIQUE (organization_id, attempt_id),
    CONSTRAINT ck_attempt_abort_fence_state CHECK (state IN ('CREATING', 'ABORTED'))
);
