-- El nodo se enciende cuando su desafío se publica: available queda solo como interruptor
-- del profesor y challenge_published espeja el estado del desafío en el Motor
-- (CHALLENGE_PUBLISHED, gate y barrido). El nodo abre con available AND challenge_published.
ALTER TABLE node ADD COLUMN challenge_published BOOLEAN NOT NULL DEFAULT TRUE;
-- Cuándo el barrido reconsultó al Motor por última vez: rota los borradores permanentes.
ALTER TABLE node ADD COLUMN challenge_published_checked_at TIMESTAMP WITH TIME ZONE;
