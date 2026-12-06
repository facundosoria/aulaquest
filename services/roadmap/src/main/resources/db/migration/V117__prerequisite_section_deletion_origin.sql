-- Conserva el origen de una baja coordinada hasta que ambos extremos vuelvan.
-- NULL distingue las bajas manuales o históricas: no se infiere un origen ni se hace backfill.
ALTER TABLE node_prerequisite ADD COLUMN deleted_with_section_id UUID REFERENCES section(id);
ALTER TABLE section_prerequisite ADD COLUMN deleted_with_section_id UUID REFERENCES section(id);
