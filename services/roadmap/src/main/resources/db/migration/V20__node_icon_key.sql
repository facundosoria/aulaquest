-- HU-43, T-43.1: ícono que el profesor elige para un desafío (P-15, catálogo cerrado).
-- Nullable: sin ícono elegido, el front sigue usando el default por tipo de nodo (CA4).
ALTER TABLE node ADD COLUMN icon_key VARCHAR(32);
