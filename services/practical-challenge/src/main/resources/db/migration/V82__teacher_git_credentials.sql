-- V75 teacher Git device credentials and one-use bootstrap codes.
--
-- Only hashes are stored: the reusable bearer and the bootstrap code are shown
-- once to the professor's local script and never kept in this database. A
-- credential is bound to its owner, challenge and canonical repository so it
-- cannot be replayed against another template. Revocation is immediate and the
-- bootstrap is consumed atomically by the exchange.
--
-- Additive: no existing reader changes behaviour.

CREATE TABLE teacher_git_authorization (
    authorization_id uuid PRIMARY KEY,
    owner_user_id    varchar(255) NOT NULL,
    challenge_id     varchar(36) NOT NULL,
    device_label     varchar(255) NOT NULL,
    repository_url   varchar(2048) NOT NULL,
    token_hash       varchar(64) NOT NULL,
    created_at       timestamptz NOT NULL,
    last_used_at     timestamptz,
    expires_at       timestamptz NOT NULL,
    revoked_at       timestamptz,
    CONSTRAINT fk_teacher_git_authorization_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT ck_teacher_git_authorization_expiry CHECK (expires_at > created_at)
);

CREATE UNIQUE INDEX uq_teacher_git_authorization_token_hash
    ON teacher_git_authorization (token_hash);

CREATE INDEX ix_teacher_git_authorization_owner_challenge
    ON teacher_git_authorization (owner_user_id, challenge_id);

CREATE INDEX ix_teacher_git_authorization_challenge
    ON teacher_git_authorization (challenge_id);

CREATE TABLE teacher_git_bootstrap (
    bootstrap_id   uuid PRIMARY KEY,
    owner_user_id  varchar(255) NOT NULL,
    challenge_id   varchar(36) NOT NULL,
    device_label   varchar(255) NOT NULL,
    repository_url varchar(2048) NOT NULL,
    bootstrap_hash varchar(64) NOT NULL,
    created_at     timestamptz NOT NULL,
    expires_at     timestamptz NOT NULL,
    consumed_at    timestamptz,
    CONSTRAINT fk_teacher_git_bootstrap_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT ck_teacher_git_bootstrap_expiry CHECK (expires_at > created_at)
);

CREATE UNIQUE INDEX uq_teacher_git_bootstrap_hash
    ON teacher_git_bootstrap (bootstrap_hash);

CREATE INDEX ix_teacher_git_bootstrap_challenge
    ON teacher_git_bootstrap (challenge_id);
