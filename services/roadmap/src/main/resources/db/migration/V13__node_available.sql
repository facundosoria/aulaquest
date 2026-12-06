-- HU-01, T-01.4: el profesor puede marcar un nodo como no disponible a mano.
-- Visible, sin tocar el progreso: solo bloquea el inicio. Default vigente.
ALTER TABLE node ADD COLUMN available BOOLEAN NOT NULL DEFAULT TRUE;
