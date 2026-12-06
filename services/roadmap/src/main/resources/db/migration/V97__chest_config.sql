-- Configuración del cofre del roadmap para el profesor (monedas, cooldown y expiración).
-- Una configuración por cohorte y por organización.
CREATE TABLE chest_config (
    id               UUID                     PRIMARY KEY,
    organization_id  UUID                     NOT NULL,
    course_cohort_id UUID                     NOT NULL,
    enabled          BOOLEAN                  NOT NULL DEFAULT TRUE,
    reward_coins     INT                      NOT NULL DEFAULT 2,
    cooldown_hours   INT                      NOT NULL DEFAULT 6,
    jitter_percent   INT                      NOT NULL DEFAULT 25,
    expiration_hours INT,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_chest_config_cohort UNIQUE (organization_id, course_cohort_id)
);
CREATE INDEX ix_chest_config_cohort ON chest_config (organization_id, course_cohort_id);
