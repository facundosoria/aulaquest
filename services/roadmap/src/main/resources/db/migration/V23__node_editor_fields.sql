-- HU-41, T-41.2: campos del editor que vivían solo en el front (P-24).
-- Todos nullables: los nodos existentes quedan en NULL y el front usa sus defaults.
ALTER TABLE node ADD COLUMN description TEXT;
ALTER TABLE node ADD COLUMN difficulty VARCHAR(16);
ALTER TABLE node ADD COLUMN resource_url TEXT;
ALTER TABLE node ADD COLUMN resource_type VARCHAR(16);
ALTER TABLE node ADD COLUMN position_x INTEGER;
ALTER TABLE node ADD COLUMN position_y INTEGER;
ALTER TABLE node ADD COLUMN biome VARCHAR(32);
