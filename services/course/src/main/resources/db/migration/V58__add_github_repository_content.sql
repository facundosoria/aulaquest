-- Contenido GITHUB_REPO: un repositorio publico de GitHub publicado en la cohorte
-- o en una de sus secciones (unidades).
--
-- Al publicar, la rama o el tag que eligio el docente se fija a su commit y se
-- guarda el arbol de archivos de ese commit. Asi el alumno ve siempre la misma
-- version aunque el repositorio cambie, y navegarlo no consume la cuota de la
-- API de GitHub: el arbol sale de esta base.

-- El CHECK inline de V21 tomo el nombre por defecto de Postgres
-- (<tabla>_<columna>_check). Se reemplaza para admitir el tipo nuevo.
ALTER TABLE course_content DROP CONSTRAINT course_content_content_kind_check;
ALTER TABLE course_content ADD CONSTRAINT course_content_content_kind_check
    CHECK (content_kind IN ('FILE', 'LINK', 'VIDEO_EXTERNAL', 'GITHUB_REPO'));

-- La version publicada del repositorio. external_url guarda el permalink del
-- commit, por eso ck_course_content_shape (V21) no cambia: un GITHUB_REPO tiene
-- URL y ninguno de los datos del storage, igual que un link.
ALTER TABLE course_content ADD COLUMN repository_owner VARCHAR(39);
ALTER TABLE course_content ADD COLUMN repository_name VARCHAR(100);
ALTER TABLE course_content ADD COLUMN repository_ref VARCHAR(255);
ALTER TABLE course_content ADD COLUMN repository_commit_sha VARCHAR(40);
ALTER TABLE course_content ADD COLUMN repository_description VARCHAR(350);
ALTER TABLE course_content ADD COLUMN repository_tree_truncated BOOLEAN;

-- Un GITHUB_REPO tiene su version completa; cualquier otro tipo, nada de ella.
ALTER TABLE course_content ADD CONSTRAINT ck_course_content_repository CHECK (
    (content_kind = 'GITHUB_REPO'
        AND repository_owner IS NOT NULL AND repository_name IS NOT NULL
        AND repository_ref IS NOT NULL AND repository_commit_sha IS NOT NULL
        AND repository_tree_truncated IS NOT NULL)
    OR
    (content_kind <> 'GITHUB_REPO'
        AND repository_owner IS NULL AND repository_name IS NULL
        AND repository_ref IS NULL AND repository_commit_sha IS NULL
        AND repository_description IS NULL AND repository_tree_truncated IS NULL)
);

-- Arbol de archivos del commit publicado: una fila por archivo o carpeta.
-- parent_path es la carpeta que lo contiene ('' para la raiz), para listar una
-- carpeta con un indice. Se borra con su contenido.
-- No lleva auditoria (V2): es una copia de GitHub que se regenera, no un dato
-- que alguien edite, y un repositorio puede sumar miles de filas.
CREATE TABLE course_content_repository_entry (
    id UUID PRIMARY KEY,
    course_content_id UUID NOT NULL REFERENCES course_content(id) ON DELETE CASCADE,
    path VARCHAR(512) NOT NULL,
    parent_path VARCHAR(512) NOT NULL,
    entry_type VARCHAR(10) NOT NULL CHECK (entry_type IN ('FILE', 'DIRECTORY')),
    size_bytes BIGINT,
    CONSTRAINT uq_repository_entry_path UNIQUE (course_content_id, path)
);

CREATE INDEX idx_repository_entry_parent
    ON course_content_repository_entry (course_content_id, parent_path);
