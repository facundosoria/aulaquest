-- Personaje y diálogos del profesor: el avatar 3D y hasta 3 frases que dice al azar.
-- Uno por profesor y por organización: la personalización es global en la organización
-- y viaja con el profesor a todos los cursos donde figure a cargo.
CREATE TABLE professor_character (
    id               UUID                     PRIMARY KEY,
    organization_id  UUID                     NOT NULL,
    professor_id     UUID                     NOT NULL,
    avatar           VARCHAR(2000)            NOT NULL,
    dialogues        VARCHAR(2000)            NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_professor_character_professor UNIQUE (organization_id, professor_id)
);
