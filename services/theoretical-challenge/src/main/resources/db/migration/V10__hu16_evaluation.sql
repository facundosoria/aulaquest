-- =============================================================================
-- HU16: Cierre del intento despachado por el G09
-- =============================================================================
-- Crea la tabla `evaluation` en el esquema `teoricos`.
-- Tambien asegura que la tabla `draft_attempt` exista si HU47 no fue mergeada
-- todavia.
--
-- CI-22: attempt_number es opcional (el motor deduce el intento de delivery_id).
-- CI-69: grade es NUMERIC(5,2) para admitir nota perfecta de 100.00.
-- CI-75: Correccion a ciegas — student_id se excluye deliberadamente de la base.
-- CI-76: Todas las marcas de tiempo se guardan como timestamptz.
-- Idempotencia: delivery_id es UNIQUE en evaluation.
-- =============================================================================

-- Tabla draft_attempt: provisional hasta que HU47 mergee la suya.
-- IF NOT EXISTS previene conflictos si HU47 entra antes a develop.
CREATE TABLE IF NOT EXISTS teoricos.draft_attempt (
    id              UUID            PRIMARY KEY,
    delivery_id     UUID            NOT NULL UNIQUE,
    content_id      UUID            NOT NULL,
    version         INTEGER         NOT NULL,
    answers         JSONB,
    closed          BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

-- Tabla evaluation (HU16):
CREATE TABLE IF NOT EXISTS teoricos.evaluation (
    id                  UUID            PRIMARY KEY,
    delivery_id         UUID            NOT NULL UNIQUE,
    attempt_number      INTEGER,
    content_id          UUID            NOT NULL REFERENCES teoricos.contents(id),
    content_version     INTEGER,
    answers_snapshot    JSONB,
    status              VARCHAR(30)     NOT NULL,
    correction          VARCHAR(30)     NOT NULL,
    grade               NUMERIC(5,2),
    closed_at           TIMESTAMPTZ,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_evaluation_status CHECK (status IN ('FINAL', 'SIN_CORRECCION')),
    CONSTRAINT ck_evaluation_correction CHECK (correction IN ('INMEDIATA', 'DIFERIDA'))
);
