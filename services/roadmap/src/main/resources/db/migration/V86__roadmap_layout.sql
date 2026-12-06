-- Layout compartido del editor. Se conserva la fila al restablecer para que
-- la versión nunca retroceda y los ETag anteriores no vuelvan a ser válidos.
CREATE TABLE roadmap_layout (
    roadmap_id UUID PRIMARY KEY REFERENCES roadmap (id),
    version BIGINT NOT NULL,
    document TEXT NOT NULL,
    updated_by UUID,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
