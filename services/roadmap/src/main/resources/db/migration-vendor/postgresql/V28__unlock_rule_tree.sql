-- HU-59, T-59.1: reglas de desbloqueo como árbol de grupos AND/OR con XP mínimo opcional.
-- La variante H2 (db/migration-vendor/h2) llega al mismo esquema por otro camino.
--
-- El dueño de la regla es un nodo o una sección (owner_type). Cada dueño tiene a lo sumo un grupo raíz
-- vigente (parent_group_id nulo); los grupos hijos cuelgan de otro grupo. Los operandos hoja apuntan a un
-- nodo o a una sección: no llevan clave foránea porque el destino depende de owner_type, igual que en el
-- modelo del grafo (T-16.4, D8), donde la integridad la cuida la aplicación.
--
-- Solo se guarda un árbol cuando la regla es más que un modo y una lista plana (grupos anidados o XP
-- mínimo). Las reglas planas siguen en node_prerequisite y section_prerequisite, que además llevan todas
-- las hojas de cualquier árbol: de ahí leen el detector de ciclos, la restauración por Courses (HU-17) y el
-- reverso «qué desbloquea este nodo».
--
-- Editar una regla reemplaza su árbol: se da de baja el anterior y se inserta el nuevo.
-- Ambas tablas llevan la cohorte del curso y baja lógica (RF-NFR-01).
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

-- Un solo grupo raíz vigente por dueño. El índice es parcial a propósito: al editar la regla el árbol
-- anterior queda dado de baja y el nuevo no choca con él, y los grupos hijos no participan.
CREATE UNIQUE INDEX uq_unlock_rule_group_root
    ON unlock_rule_group (owner_id, owner_type)
    WHERE parent_group_id IS NULL AND deleted_at IS NULL;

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
