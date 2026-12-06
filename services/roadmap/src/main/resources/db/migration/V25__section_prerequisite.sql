-- Reglas de prerrequisito entre unidades (secciones) del mismo roadmap.
-- Cada unidad elige cómo combinar sus requisitos (todos/AND o alguno/OR).
-- Por defecto AND, igual que los nodos (V7). Las unidades existentes quedan en AND.
ALTER TABLE section ADD COLUMN prerequisite_mode VARCHAR(10) NOT NULL DEFAULT 'AND';

-- Arista de prerrequisito entre dos unidades del mismo roadmap: la unidad
-- exige tener completa (todos sus nodos obligatorios superados) a la
-- prerrequisito antes de entrar. Misma baja lógica que node_prerequisite (V5).
CREATE TABLE section_prerequisite (
    id                       UUID PRIMARY KEY,
    section_id               UUID NOT NULL REFERENCES section (id),
    prerequisite_section_id  UUID NOT NULL REFERENCES section (id),
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at               TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_section_prerequisite UNIQUE (section_id, prerequisite_section_id)
);
CREATE INDEX idx_section_prerequisite_section ON section_prerequisite (section_id);
CREATE INDEX idx_section_prerequisite_prerequisite ON section_prerequisite (prerequisite_section_id);
