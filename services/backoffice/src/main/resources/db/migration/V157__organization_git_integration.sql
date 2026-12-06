-- V157__organization_git_integration.sql
-- GitHub App integration scoped by AulaQuest organization (issue #199 follow-up).
-- Previous singleton integration rows are archived without assigning a tenant.
-- An operator may migrate an explicitly approved installation after this schema
-- upgrade using the runbook; Flyway never attributes legacy rows to an organization.

-- 1. One integration per organization.
ALTER TABLE administration.git_integration
    RENAME TO git_integration_legacy;

COMMENT ON TABLE administration.git_integration_legacy
    IS 'Archived pre-V157 Git integration rows; no organization is inferred by Flyway';

CREATE TABLE administration.git_integration (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID         NOT NULL,
    provider        VARCHAR(20)  NOT NULL,
    organization    VARCHAR(100) NOT NULL,
    api_base_url    VARCHAR(255) NOT NULL,
    installation_id BIGINT      NOT NULL,
    enabled         BOOLEAN      NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    created_by      VARCHAR(100),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by      VARCHAR(100),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_git_integration_organization_id UNIQUE (organization_id),
    CONSTRAINT uq_git_integration_installation_id UNIQUE (installation_id),
    CONSTRAINT ck_git_integration_provider CHECK (provider IN ('GITHUB')),
    CONSTRAINT ck_git_integration_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_git_integration_organization CHECK (length(trim(organization)) > 0),
    CONSTRAINT ck_git_integration_api_base_url CHECK (length(trim(api_base_url)) > 0)
);

COMMENT ON TABLE administration.git_integration
    IS 'Git integration per organization; one row per organization, no secrets';
COMMENT ON COLUMN administration.git_integration.organization_id
    IS 'AulaQuest organization UUID owned by Users; never a default or a fallback tenant';

-- 2. Active installation flows, per organization. The previous table is kept as
--    history exactly as it was: no tenant is assigned and no pending row is
--    marked consumed, so a legacy state can never pretend to be a success.
ALTER TABLE administration.git_installation_flow
    RENAME TO git_installation_flow_legacy;

COMMENT ON TABLE administration.git_installation_flow_legacy
    IS 'Archived pre-V157 installation flows; kept as history without an assigned tenant';

CREATE TABLE administration.git_installation_flow (
    id                          UUID         NOT NULL,
    organization_id             UUID         NOT NULL,
    state_hash                  VARCHAR(64)  NOT NULL,
    requested_by                VARCHAR(100),
    expires_at                  TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at                 TIMESTAMP WITH TIME ZONE,
    installation_id             BIGINT,
    verification_installation_id BIGINT,
    return_path                 VARCHAR(512),
    CONSTRAINT pk_git_installation_flow PRIMARY KEY (id),
    CONSTRAINT uq_git_installation_flow_organization_state_hash UNIQUE (state_hash),
    CONSTRAINT ck_git_installation_flow_active_verification_id
        CHECK (verification_installation_id IS NULL OR verification_installation_id > 0),
    CONSTRAINT ck_git_installation_flow_active_return_path CHECK (
        return_path IS NULL OR return_path ~ '^/o/[a-z0-9][a-z0-9-]{0,62}/admin/settings$')
);

COMMENT ON TABLE administration.git_installation_flow
    IS 'Active installation flows scoped by organization; only the state hash is persisted';
COMMENT ON COLUMN administration.git_installation_flow.organization_id
    IS 'Organization that owns the flow, derived from the trusted Gateway context when it starts';
COMMENT ON COLUMN administration.git_installation_flow.return_path
    IS 'Validated relative frontend path used only for navigation after the callback';

CREATE UNIQUE INDEX uq_git_installation_flow_organization_pending
    ON administration.git_installation_flow (organization_id)
    WHERE consumed_at IS NULL;

CREATE INDEX idx_git_installation_flow_organization_expires_at
    ON administration.git_installation_flow (expires_at);

-- 3. Idempotency-Key scoped by organization. The previous keys are archived:
--    reusing one across tenants would leak a response, so they are not migrated.
ALTER TABLE administration.git_integration_idempotency
    RENAME TO git_integration_idempotency_legacy;

COMMENT ON TABLE administration.git_integration_idempotency_legacy
    IS 'Archived pre-V157 idempotency keys; invalidated as responses because they have no tenant';

CREATE TABLE administration.git_integration_idempotency (
    organization_id UUID         NOT NULL,
    id              VARCHAR(200) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_git_integration_idempotency PRIMARY KEY (organization_id, id)
);

COMMENT ON TABLE administration.git_integration_idempotency
    IS 'Idempotency-Key of the Git integration PUT, unique per organization';
