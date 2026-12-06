-- HT-32, T-32.1 (HU-01 CA8): el Motor dio de baja el desafío del nodo (CHALLENGE_ARCHIVED).
-- Es una marca aparte de available: available es el interruptor del profesor y
-- esta dice por qué el gate bloquea (challenge_unavailable). No toca el progreso.
ALTER TABLE node ADD COLUMN challenge_unavailable BOOLEAN NOT NULL DEFAULT FALSE;
