-- HU-59, T-59.1: reglas de desbloqueo como árbol de grupos AND/OR con XP mínimo opcional.
-- Misma estructura que db/migration-vendor/postgresql/V28; allá están los comentarios de diseño.
CREATE TABLE unlock_rule_group (
    id                UUID PRIMARY KEY,
    course_cohort_id  UUID NOT NULL,
    owner_id          UUID NOT NULL,
    owner_type        VARCHAR(10) NOT NULL,
    parent_group_id   UUID REFERENCES unlock_rule_group (id),
    op                VARCHAR(10) NOT NULL,
    min_xp            BIGINT,
    sort_order        INT NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_unlock_rule_group_owner_type CHECK (owner_type IN ('NODE', 'SECTION')),
    CONSTRAINT ck_unlock_rule_group_op CHECK (op IN ('AND', 'OR')),
    CONSTRAINT ck_unlock_rule_group_min_xp CHECK (min_xp IS NULL OR min_xp >= 0)
);
CREATE INDEX idx_unlock_rule_group_owner ON unlock_rule_group (owner_id, owner_type);
CREATE INDEX idx_unlock_rule_group_parent ON unlock_rule_group (parent_group_id);
CREATE INDEX idx_unlock_rule_group_cohort ON unlock_rule_group (course_cohort_id);

-- H2 (la base de los tests) no soporta índices parciales (WHERE en CREATE INDEX). Se emula el índice
-- parcial de PostgreSQL con una columna calculada que solo vale en el grupo raíz vigente: así hay un
-- solo raíz vivo por dueño y los hijos y los dados de baja (NULL) no colisionan.
ALTER TABLE unlock_rule_group ADD COLUMN root_owner_key UUID
    GENERATED ALWAYS AS (CASE WHEN parent_group_id IS NULL AND deleted_at IS NULL THEN owner_id ELSE NULL END);
CREATE UNIQUE INDEX uq_unlock_rule_group_root ON unlock_rule_group (root_owner_key, owner_type);

CREATE TABLE unlock_rule_operand (
    id                UUID PRIMARY KEY,
    course_cohort_id  UUID NOT NULL,
    group_id          UUID NOT NULL REFERENCES unlock_rule_group (id),
    element_id        UUID NOT NULL,
    sort_order        INT NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_unlock_rule_operand UNIQUE (group_id, element_id)
);
CREATE INDEX idx_unlock_rule_operand_group ON unlock_rule_operand (group_id);
CREATE INDEX idx_unlock_rule_operand_element ON unlock_rule_operand (element_id);
CREATE INDEX idx_unlock_rule_operand_cohort ON unlock_rule_operand (course_cohort_id);
