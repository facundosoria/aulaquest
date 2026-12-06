-- V39__git_integration_global_repository.sql
-- Integracion GitHub App global para el repositorio de templates de Practicos (issue #199).
-- No se guardan secretos: solo el vinculo (organizacion + installation_id) y los flujos de
-- instalacion temporales, de los que se persiste unicamente el hash del state.

CREATE TABLE IF NOT EXISTS administration.git_integration (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scope           VARCHAR(30)  NOT NULL,
    provider        VARCHAR(20)  NOT NULL,
    organization    VARCHAR(100) NOT NULL,
    api_base_url    VARCHAR(255) NOT NULL,
    installation_id BIGINT       NOT NULL,
    enabled         BOOLEAN      NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    created_by      VARCHAR(100),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by      VARCHAR(100),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_git_integration_scope UNIQUE (scope),
    CONSTRAINT ck_git_integration_scope CHECK (scope IN ('GLOBAL_REPOSITORY')),
    CONSTRAINT ck_git_integration_provider CHECK (provider IN ('GITHUB')),
    CONSTRAINT ck_git_integration_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_git_integration_organization CHECK (length(trim(organization)) > 0),
    CONSTRAINT ck_git_integration_api_base_url CHECK (length(trim(api_base_url)) > 0)
);

COMMENT ON TABLE administration.git_integration IS 'Integracion Git global por entorno (issue #199); una fila por scope, sin secretos';

CREATE TABLE IF NOT EXISTS administration.git_installation_flow (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    integration_scope      VARCHAR(30)  NOT NULL,
    requested_organization VARCHAR(100) NOT NULL,
    state_hash             VARCHAR(64)  NOT NULL,
    requested_by           VARCHAR(100),
    expires_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at            TIMESTAMP WITH TIME ZONE,
    installation_id        BIGINT,
    CONSTRAINT uq_git_installation_flow_state_hash UNIQUE (state_hash),
    CONSTRAINT ck_git_installation_flow_scope CHECK (integration_scope IN ('GLOBAL_REPOSITORY'))
);

COMMENT ON COLUMN administration.git_installation_flow.state_hash IS 'SHA-256 hex del state; el valor plano nunca se persiste';

CREATE INDEX IF NOT EXISTS idx_git_installation_flow_pending
    ON administration.git_installation_flow (integration_scope, expires_at)
    WHERE consumed_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_git_installation_flow_expires_at
    ON administration.git_installation_flow (expires_at);

-- Idempotency-Key del PUT: a diferencia de idempotency_key (parametros) guarda el hash del
-- request para responder 409 cuando la misma key llega con un body distinto. No guarda la
-- respuesta: un replay devuelve el estado actual de la integracion.
CREATE TABLE IF NOT EXISTS administration.git_integration_idempotency (
    id            VARCHAR(200) PRIMARY KEY,
    request_hash  VARCHAR(64)  NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
