-- V20260926130000: HU64 - cada desafio del motor tiene un solo profesor dueno.
--
-- El primer profesor que compone contenido para un challengeId lo reclama; los
-- demas reciben 403 (review del PR #27). La clave primaria hace el reclamo atomico:
-- dos composiciones simultaneas del mismo desafio nuevo no pueden ganar las dos, y
-- solo la que inserta la fila escribe THEORETICAL_CONTENT_PERSISTED.
CREATE TABLE IF NOT EXISTS teoricos.challenge_owner (
    challenge_id    UUID            PRIMARY KEY,
    author_id       VARCHAR(64)     NOT NULL,
    claimed_at      TIMESTAMPTZ     NOT NULL
);

-- Los desafios que ya tienen contenido quedan del autor de su primer contenido.
INSERT INTO teoricos.challenge_owner (challenge_id, author_id, claimed_at)
SELECT DISTINCT ON (challenge_id) challenge_id, author_id, created_at
FROM teoricos.contents
WHERE challenge_id IS NOT NULL
ORDER BY challenge_id, created_at;
