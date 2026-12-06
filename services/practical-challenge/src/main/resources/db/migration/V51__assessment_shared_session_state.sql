-- V51 shared hot-path state of the assessment sessions (S3-HU16).
-- Every instance of the service reads and writes these rows, so a device proof challenge issued
-- by one instance can be consumed by another, and the exchange rate limit counts the requests of
-- a source across instances. Both tables hold short-lived state, not evidence: a challenge row is
-- deleted when it is consumed or expires, and a hit row once it leaves its window.

CREATE TABLE assessment_signature_challenges (
    challenge_id varchar(36) NOT NULL,
    session_id varchar(36) NOT NULL,
    attempt_id varchar(36) NOT NULL,
    challenge varchar(64) NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_assessment_signature_challenges PRIMARY KEY (challenge_id)
);

CREATE INDEX ix_assessment_signature_challenges_expires_at
    ON assessment_signature_challenges (expires_at);

CREATE TABLE assessment_rate_limit_hits (
    hit_id bigint GENERATED ALWAYS AS IDENTITY,
    bucket varchar(32) NOT NULL,
    rate_key varchar(64) NOT NULL,
    hit_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_assessment_rate_limit_hits PRIMARY KEY (hit_id)
);

CREATE INDEX ix_assessment_rate_limit_hits_key
    ON assessment_rate_limit_hits (bucket, rate_key, hit_at);
