-- Bioma visual de la sección (RF-CUR-04): cómo dibuja el front su mapa hexagonal. Catálogo cerrado (enum Biome).
-- Nullable: sin bioma elegido, el front dibuja pradera. Las secciones existentes quedan en NULL.
ALTER TABLE section ADD COLUMN biome VARCHAR(16);
