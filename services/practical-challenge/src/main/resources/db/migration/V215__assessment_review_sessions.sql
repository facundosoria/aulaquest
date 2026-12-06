-- V215 assessment review sessions: one-time codes a teacher asks for to open a frozen submission
-- in the desktop reviewer mode, the review token each exchange hands out, and the verified ZIP the
-- mode downloads. Only the HMAC of the code and the SHA-256 of the token are stored. attempt_id and
-- teacher_id are plain columns on purpose: this module has no relation to the attempt entity.
-- live_attempt_id is unique and nullable: it holds the attempt id while the code is live and null
-- once it is exchanged or replaced, so an attempt can never have two live codes. The archive keeps
-- its own row so authoring reads never load the bytes. This script only runs in the prod profile
-- (Flyway enabled); dev and tests keep Hibernate ddl-auto against H2.

CREATE TABLE assessment_review_sessions (
    review_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    teacher_id varchar(255) NOT NULL,
    code_hash varchar(64) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    code_expires_at timestamp(6) with time zone NOT NULL,
    consumed_at timestamp(6) with time zone,
    invalidated_at timestamp(6) with time zone,
    live_attempt_id varchar(36),
    token_hash varchar(64),
    token_expires_at timestamp(6) with time zone,
    CONSTRAINT pk_assessment_review_sessions PRIMARY KEY (review_id),
    CONSTRAINT uq_review_code_hash UNIQUE (code_hash),
    CONSTRAINT uq_review_live_attempt UNIQUE (live_attempt_id),
    CONSTRAINT uq_review_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_review_session_attempt_created
    ON assessment_review_sessions (attempt_id, created_at);

CREATE TABLE assessment_review_archives (
    review_id uuid NOT NULL,
    archive bytea NOT NULL,
    sha256 varchar(64) NOT NULL,
    byte_length bigint NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_assessment_review_archives PRIMARY KEY (review_id)
);
