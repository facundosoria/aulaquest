-- V20261113120000: audiencia del desafio (Etapa 1).
--
-- El profesor puede restringir un desafio a un subconjunto de la cohorte: la union de grupos de Cursos y
-- alumnos sueltos. Sin reglas, el desafio es para todos. Las reglas viven en su tabla, con baja logica como
-- el resto (HU20): al cambiar la audiencia se da de baja la regla que sale y se crea la que entra.
--
-- El indice unico es parcial (solo reglas activas) para que una regla dada de baja y vuelta a agregar no
-- choque con la baja anterior.
--
-- La auditoria del cambio va en la fila del desafio (challenge_owner). challenge_history no se usa: sus
-- entradas son versiones del cuestionario y exigen un contenido.
ALTER TABLE teoricos.challenge_owner
    ADD COLUMN audience_updated_by VARCHAR(64),
    ADD COLUMN audience_updated_at TIMESTAMPTZ;

CREATE TABLE teoricos.challenge_audience_rule (
    id           UUID         PRIMARY KEY,
    challenge_id UUID         NOT NULL REFERENCES teoricos.challenge_owner (challenge_id),
    rule_kind    VARCHAR(16)  NOT NULL CHECK (rule_kind IN ('GROUP', 'STUDENT')),
    ref_id       UUID         NOT NULL,
    created_by   VARCHAR(64)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    deleted_at   TIMESTAMPTZ
);

CREATE UNIQUE INDEX uq_challenge_audience_rule_activa
    ON teoricos.challenge_audience_rule (challenge_id, rule_kind, ref_id)
    WHERE deleted_at IS NULL;
