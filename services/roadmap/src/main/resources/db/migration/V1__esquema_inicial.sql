-- Roadmap (Tema 10). Sin borrado físico: baja lógica con eliminado_en (RF-NFR-01).

CREATE TABLE roadmap (
    id           UUID PRIMARY KEY,
    curso_id     UUID NOT NULL UNIQUE,
    archivado    BOOLEAN NOT NULL DEFAULT FALSE,
    creado_en    TIMESTAMP WITH TIME ZONE NOT NULL,
    eliminado_en TIMESTAMP WITH TIME ZONE
);

CREATE TABLE seccion (
    id           UUID PRIMARY KEY,
    roadmap_id   UUID NOT NULL REFERENCES roadmap (id),
    nombre       VARCHAR(255) NOT NULL,
    orden        INTEGER NOT NULL,
    umbral_xp    INTEGER NOT NULL,
    creado_en    TIMESTAMP WITH TIME ZONE NOT NULL,
    eliminado_en TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_seccion_roadmap ON seccion (roadmap_id);

CREATE TABLE nodo (
    id                UUID PRIMARY KEY,
    seccion_id        UUID NOT NULL REFERENCES seccion (id),
    tipo              VARCHAR(30) NOT NULL,
    nombre            VARCHAR(255) NOT NULL,
    orden             INTEGER NOT NULL,
    desafio_id        UUID,
    obligatorio       BOOLEAN NOT NULL DEFAULT FALSE,
    recuperacion_vida BOOLEAN NOT NULL DEFAULT FALSE,
    creado_en         TIMESTAMP WITH TIME ZONE NOT NULL,
    eliminado_en      TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_nodo_seccion ON nodo (seccion_id);
CREATE INDEX idx_nodo_desafio ON nodo (desafio_id);

CREATE TABLE estudiante_curso (
    id             UUID PRIMARY KEY,
    curso_id       UUID NOT NULL,
    estudiante_id  UUID NOT NULL,
    activo         BOOLEAN NOT NULL,
    xp_total       BIGINT NOT NULL DEFAULT 0,
    vidas          INTEGER NOT NULL,
    vidas_perdidas INTEGER NOT NULL DEFAULT 0,
    creado_en      TIMESTAMP WITH TIME ZONE NOT NULL,
    eliminado_en   TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_estudiante_curso UNIQUE (curso_id, estudiante_id)
);

-- Append-only. event_id único: un evento duplicado no suma XP dos veces.
CREATE TABLE xp_movimiento (
    id            UUID PRIMARY KEY,
    event_id      UUID NOT NULL UNIQUE,
    curso_id      UUID NOT NULL,
    estudiante_id UUID NOT NULL,
    desafio_id    UUID NOT NULL,
    seccion_id    UUID REFERENCES seccion (id),
    xp            BIGINT NOT NULL,
    registrado_en TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_xp_estudiante_seccion ON xp_movimiento (estudiante_id, seccion_id);

CREATE TABLE nodo_completado (
    id            UUID PRIMARY KEY,
    estudiante_id UUID NOT NULL,
    nodo_id       UUID NOT NULL REFERENCES nodo (id),
    completado_en TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_nodo_completado UNIQUE (estudiante_id, nodo_id)
);
