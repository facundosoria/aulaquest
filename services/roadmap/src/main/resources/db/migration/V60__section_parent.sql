-- HU-58 CA6, T-58.2 (fase 1): subsecciones como zonas dentro de la unidad. Una
-- subsección es una fila de section con su unidad padre, como CourseSection en
-- Courses y HAS_SUBSECTION en Neo4j. Un solo nivel: el padre es siempre raíz
-- (lo valida el servicio). El sort_order de una hija es relativo a sus hermanas.
-- SQL común a PostgreSQL y H2.

-- Null en las unidades raíz, que son todas las que ya existen.
ALTER TABLE section ADD COLUMN parent_section_id UUID;

ALTER TABLE section ADD CONSTRAINT fk_section_parent
    FOREIGN KEY (parent_section_id) REFERENCES section (id);

-- Una unidad no puede ser su propia subsección.
ALTER TABLE section ADD CONSTRAINT ck_section_parent_not_self
    CHECK (parent_section_id IS NULL OR parent_section_id <> id);

-- Las hijas de una unidad se buscan por el padre (respuesta anidada, completitud, baja).
CREATE INDEX idx_section_parent ON section (parent_section_id);
