-- Teacher Git credential profile: private groups, immutable per-credential
-- expiration, access mode and full history.
--
-- Additive forward migration. Existing rows keep their exact stored expiry,
-- become read-write, ungrouped and legacy (history_complete = false); no
-- deadline is recalculated and no owner or organization is backfilled. The
-- organization of a credential is still derived from its persisted challenge.

CREATE TABLE teacher_git_credential_group (
    group_id        uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    owner_user_id   varchar(255) NOT NULL,
    name            varchar(80) NOT NULL,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    deleted_at      timestamptz
);

CREATE UNIQUE INDEX uq_teacher_git_credential_group_live_name
    ON teacher_git_credential_group (organization_id, owner_user_id, lower(name))
    WHERE deleted_at IS NULL;

CREATE INDEX ix_teacher_git_credential_group_owner
    ON teacher_git_credential_group (organization_id, owner_user_id, deleted_at);

CREATE INDEX ix_teacher_git_credential_group_owner_name
    ON teacher_git_credential_group (organization_id, owner_user_id, name);

ALTER TABLE teacher_git_authorization ALTER COLUMN expires_at DROP NOT NULL;
ALTER TABLE teacher_git_authorization DROP CONSTRAINT ck_teacher_git_authorization_expiry;
ALTER TABLE teacher_git_authorization ADD CONSTRAINT ck_teacher_git_authorization_expiry
    CHECK (expires_at IS NULL OR expires_at > created_at);

ALTER TABLE teacher_git_authorization ADD COLUMN token_prefix varchar(6);
ALTER TABLE teacher_git_authorization ADD COLUMN group_id uuid;
ALTER TABLE teacher_git_authorization ADD COLUMN access_mode varchar(16) NOT NULL DEFAULT 'READ_WRITE';
ALTER TABLE teacher_git_authorization ADD COLUMN history_complete boolean NOT NULL DEFAULT FALSE;

ALTER TABLE teacher_git_authorization ADD CONSTRAINT ck_teacher_git_authorization_access_mode
    CHECK (access_mode IN ('READ_ONLY', 'READ_WRITE'));
ALTER TABLE teacher_git_authorization ADD CONSTRAINT ck_teacher_git_authorization_token_prefix
    CHECK (token_prefix IS NULL OR length(token_prefix) = 6);
ALTER TABLE teacher_git_authorization ADD CONSTRAINT fk_teacher_git_authorization_group
    FOREIGN KEY (group_id) REFERENCES teacher_git_credential_group (group_id);

CREATE INDEX ix_teacher_git_authorization_owner_org
    ON teacher_git_authorization (owner_user_id, challenge_id, created_at);
CREATE INDEX ix_teacher_git_authorization_group
    ON teacher_git_authorization (group_id);

ALTER TABLE teacher_git_bootstrap ADD COLUMN group_id uuid;
ALTER TABLE teacher_git_bootstrap ADD COLUMN access_mode varchar(16) NOT NULL DEFAULT 'READ_WRITE';
ALTER TABLE teacher_git_bootstrap ADD COLUMN cancelled_at timestamptz;
ALTER TABLE teacher_git_bootstrap ADD COLUMN expiration_mode varchar(16) NOT NULL DEFAULT 'DURATION';
ALTER TABLE teacher_git_bootstrap ADD COLUMN credential_ttl_seconds bigint;
ALTER TABLE teacher_git_bootstrap ADD COLUMN credential_expires_at timestamptz;

ALTER TABLE teacher_git_bootstrap ADD CONSTRAINT ck_teacher_git_bootstrap_access_mode
    CHECK (access_mode IN ('READ_ONLY', 'READ_WRITE'));
ALTER TABLE teacher_git_bootstrap ADD CONSTRAINT ck_teacher_git_bootstrap_expiration_mode
    CHECK (expiration_mode IN ('DURATION', 'DATE', 'NEVER'));
ALTER TABLE teacher_git_bootstrap ADD CONSTRAINT ck_teacher_git_bootstrap_expiration_binding
    CHECK (
        (expiration_mode = 'DURATION'
            AND credential_expires_at IS NULL
            AND (credential_ttl_seconds IS NULL OR credential_ttl_seconds > 0))
        OR (expiration_mode = 'DATE'
            AND credential_expires_at IS NOT NULL
            AND credential_ttl_seconds IS NULL)
        OR (expiration_mode = 'NEVER'
            AND credential_expires_at IS NULL
            AND credential_ttl_seconds IS NULL)
    );
ALTER TABLE teacher_git_bootstrap ADD CONSTRAINT fk_teacher_git_bootstrap_group
    FOREIGN KEY (group_id) REFERENCES teacher_git_credential_group (group_id);

CREATE INDEX ix_teacher_git_bootstrap_group
    ON teacher_git_bootstrap (group_id);
CREATE INDEX ix_teacher_git_bootstrap_pending
    ON teacher_git_bootstrap (owner_user_id, group_id, consumed_at, cancelled_at);

CREATE TABLE teacher_git_credential_activity (
    event_id         uuid PRIMARY KEY,
    organization_id  uuid NOT NULL,
    owner_user_id    varchar(255) NOT NULL,
    occurred_at      timestamptz NOT NULL,
    authorization_id uuid,
    challenge_id     varchar(36),
    device_label     varchar(255),
    group_id         uuid,
    group_name       varchar(80),
    action           varchar(32) NOT NULL,
    outcome          varchar(32) NOT NULL,
    reason_code      varchar(32),
    changes          jsonb NOT NULL DEFAULT '[]'::jsonb,
    CONSTRAINT fk_teacher_git_credential_activity_authorization
        FOREIGN KEY (authorization_id) REFERENCES teacher_git_authorization (authorization_id),
    CONSTRAINT fk_teacher_git_credential_activity_group
        FOREIGN KEY (group_id) REFERENCES teacher_git_credential_group (group_id),
    CONSTRAINT ck_teacher_git_credential_activity_action CHECK (action IN (
        'CREATED', 'RENAMED', 'GROUP_CHANGED', 'ACCESS_REDUCED', 'REVOKED',
        'GROUP_CREATED', 'GROUP_RENAMED', 'GROUP_DELETED',
        'GIT_DISCOVERY', 'GIT_READ', 'GIT_WRITE', 'GIT_AUTHENTICATION')),
    CONSTRAINT ck_teacher_git_credential_activity_outcome
        CHECK (outcome IN ('SUCCEEDED', 'REJECTED', 'FAILED')),
    CONSTRAINT ck_teacher_git_credential_activity_reason CHECK (reason_code IS NULL OR reason_code IN (
        'READ_ONLY', 'EXPIRED', 'REVOKED', 'CHALLENGE_ACCESS_DENIED', 'REPOSITORY_MISMATCH',
        'WRONG_CHALLENGE', 'REF_POLICY', 'PRE_RECEIVE', 'CAS_CONFLICT', 'INVALID_PROTOCOL',
        'UPSTREAM', 'INTERRUPTED', 'UNVERIFIED_RESULT'))
);

CREATE INDEX ix_teacher_git_credential_activity_owner
    ON teacher_git_credential_activity (organization_id, owner_user_id, occurred_at, event_id);
CREATE INDEX ix_teacher_git_credential_activity_authorization
    ON teacher_git_credential_activity (authorization_id);
CREATE INDEX ix_teacher_git_credential_activity_group
    ON teacher_git_credential_activity (group_id);
