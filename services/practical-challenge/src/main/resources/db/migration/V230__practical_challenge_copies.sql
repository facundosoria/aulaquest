-- Durable records of a practical challenge copy requested by Motor. The destination challenge id is the
-- idempotency key: a replay answers the repository the first copy produced, a different body on the same key
-- is a conflict, and a copy that failed after creating its repository is left as cleanup_pending instead of
-- being retried over a possibly incomplete repository. Additive: no existing row or reader is touched.
CREATE TABLE practical_challenge_copies (
    destination_challenge_id varchar(36) PRIMARY KEY,
    organization_id uuid NOT NULL,
    source_challenge_id varchar(36) NOT NULL,
    source_revision varchar(64) NOT NULL,
    source_repository varchar(255) NOT NULL,
    source_commit varchar(64) NOT NULL,
    target_professor_id varchar(255) NOT NULL,
    repository_url varchar(255),
    request_hash varchar(64) NOT NULL,
    status varchar(32) NOT NULL,
    failure_code varchar(64),
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL
);
