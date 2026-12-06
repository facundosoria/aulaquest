-- Keep the global parameter and system-setting catalogs as defaults while storing each
-- organization's changes independently.

CREATE TABLE administration.organization_parameter (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    param_key VARCHAR(50) NOT NULL,
    value JSONB NOT NULL,
    version INTEGER NOT NULL CHECK (version >= 1),
    updated_by VARCHAR(100),
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_organization_parameter_definition
        FOREIGN KEY (param_key) REFERENCES administration.global_parameter (param_key),
    CONSTRAINT uq_organization_parameter_org_key UNIQUE (organization_id, param_key)
);

CREATE INDEX idx_organization_parameter_org
    ON administration.organization_parameter (organization_id, param_key);

CREATE TABLE administration.organization_parameter_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    param_key VARCHAR(50) NOT NULL,
    value JSONB NOT NULL,
    version INTEGER NOT NULL CHECK (version >= 1),
    reason TEXT NOT NULL,
    updated_by VARCHAR(100),
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_organization_parameter_history_definition
        FOREIGN KEY (param_key) REFERENCES administration.global_parameter (param_key),
    CONSTRAINT uq_organization_parameter_history_version
        UNIQUE (organization_id, param_key, version)
);

CREATE INDEX idx_organization_parameter_history_org_key_version
    ON administration.organization_parameter_history (organization_id, param_key, version);

CREATE TABLE administration.organization_system_setting (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    setting_key VARCHAR(10) NOT NULL,
    value TEXT NOT NULL CHECK (btrim(value) <> ''),
    version INTEGER NOT NULL CHECK (version >= 1),
    updated_by VARCHAR(100),
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_organization_system_setting_default
        FOREIGN KEY (setting_key) REFERENCES administration.system_setting (setting_key),
    CONSTRAINT uq_organization_system_setting_org_key UNIQUE (organization_id, setting_key)
);

CREATE INDEX idx_organization_system_setting_org
    ON administration.organization_system_setting (organization_id, setting_key);
