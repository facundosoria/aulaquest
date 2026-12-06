-- Borradores del creador de desafios teoricos: cada profesor guarda el cuestionario que esta armando.
-- El contenido es JSON libre; el back solo valida su tamano.
-- HU112: la organizacion y el profesor van NOT NULL y sin DEFAULT. La baja es logica (deleted_at); la app no
-- tiene DELETE por la revocacion de HU20 sobre las default privileges de V2, asi que no hace falta GRANT.
CREATE TABLE teoricos.quiz_draft (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    professor_id VARCHAR(64) NOT NULL,
    content JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ,
    -- Control optimista de QuizDraftEntity (@Version).
    version BIGINT NOT NULL
);
CREATE INDEX idx_quiz_draft_organization_professor
    ON teoricos.quiz_draft (organization_id, professor_id, updated_at DESC)
    WHERE deleted_at IS NULL;
