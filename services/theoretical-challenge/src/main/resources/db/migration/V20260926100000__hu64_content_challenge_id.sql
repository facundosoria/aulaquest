-- V20260926100000: HU64 - el contenido teorico queda atado al desafio del motor.
--
-- El profesor llega a la autoria por el redirect del motor con el challengeId
-- (UUID del motor). Un desafio puede tener varios contenidos a lo largo del
-- tiempo (los contenidos son inmutables: editar es componer otro), y el vigente
-- es el ultimo. Por eso el indice no es unico.
--
-- Las filas previas quedan con challenge_id NULL: nacieron antes del contrato con
-- el motor y ningun intento puede abrirse sobre ellas.
ALTER TABLE teoricos.contents ADD COLUMN challenge_id UUID;

CREATE INDEX IF NOT EXISTS ix_contents_challenge_created
    ON teoricos.contents (challenge_id, created_at DESC);
