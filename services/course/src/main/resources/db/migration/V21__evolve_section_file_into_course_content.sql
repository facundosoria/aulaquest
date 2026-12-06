-- Contenido academico de una cohorte: archivos, links y videos externos.
--
-- section_file (V17) guardaba solo archivos atados a una seccion. El contenido
-- pasa a colgar de la cohorte (obligatoria) y, opcionalmente, de una seccion.
-- Los archivos siguen viviendo en el object storage (Garage): aca solo queda su
-- metadata y el object_key. Los links y los videos externos guardan external_url
-- y no usan el storage.
--
-- V17 ya esta aplicada en los entornos, asi que no se edita: se evoluciona la
-- tabla con esta migracion.

-- El trigger de auditoria (V2) escribe en <tabla>_audit usando TG_TABLE_NAME,
-- asi que la tabla y su auditoria se renombran juntas.
ALTER TABLE section_file RENAME TO course_content;
ALTER TABLE section_file_audit RENAME TO course_content_audit;
ALTER TRIGGER trg_section_file_audit ON course_content RENAME TO trg_course_content_audit;
ALTER INDEX section_file_pkey RENAME TO course_content_pkey;

-- La cohorte es obligatoria. Las filas existentes la toman de su seccion.
ALTER TABLE course_content ADD COLUMN course_cohort_id UUID REFERENCES course_cohort(id);
UPDATE course_content content
    SET course_cohort_id = section.course_cohort_id
    FROM course_section section
    WHERE section.id = content.course_section_id;
ALTER TABLE course_content ALTER COLUMN course_cohort_id SET NOT NULL;

-- La seccion pasa a ser opcional: sin seccion, el contenido es de la cohorte.
ALTER TABLE course_content ALTER COLUMN course_section_id DROP NOT NULL;

-- Titulo visible del contenido. Las filas existentes usan el nombre del archivo.
ALTER TABLE course_content ADD COLUMN title VARCHAR(200);
UPDATE course_content SET title = LEFT(original_name, 200);
ALTER TABLE course_content ALTER COLUMN title SET NOT NULL;

-- Tipo de contenido. Se llama content_kind para no confundirse con content_type,
-- que es el tipo MIME del archivo.
ALTER TABLE course_content ADD COLUMN content_kind VARCHAR(20) NOT NULL DEFAULT 'FILE'
    CHECK (content_kind IN ('FILE', 'LINK', 'VIDEO_EXTERNAL'));
ALTER TABLE course_content ALTER COLUMN content_kind DROP DEFAULT;

-- Solo para LINK y VIDEO_EXTERNAL.
ALTER TABLE course_content ADD COLUMN external_url VARCHAR(2048);

-- Los datos del archivo dejan de ser obligatorios: un link no los tiene.
ALTER TABLE course_content ALTER COLUMN object_key DROP NOT NULL;
ALTER TABLE course_content ALTER COLUMN original_name DROP NOT NULL;
ALTER TABLE course_content ALTER COLUMN content_type DROP NOT NULL;
ALTER TABLE course_content ALTER COLUMN size_bytes DROP NOT NULL;

-- Un archivo tiene todo lo del storage y ninguna URL; un link o un video externo
-- tiene URL y ninguno de los datos del storage. Asi no queda una fila a medias.
ALTER TABLE course_content ADD CONSTRAINT ck_course_content_shape CHECK (
    (content_kind = 'FILE'
        AND object_key IS NOT NULL AND original_name IS NOT NULL
        AND content_type IS NOT NULL AND size_bytes IS NOT NULL
        AND external_url IS NULL)
    OR
    (content_kind <> 'FILE'
        AND external_url IS NOT NULL AND object_key IS NULL
        AND original_name IS NULL AND content_type IS NULL AND size_bytes IS NULL)
);

-- Los indices siguen a la tabla. El de object_key sigue siendo unico: Postgres
-- admite varios NULL, que es lo que tienen los links.
ALTER INDEX uq_section_file_object_key RENAME TO uq_course_content_object_key;
ALTER INDEX idx_section_file_status_created RENAME TO idx_course_content_status_created;
DROP INDEX idx_section_file_section;

-- Listado del contenido de una cohorte, con o sin seccion.
CREATE INDEX idx_course_content_cohort
    ON course_content (course_cohort_id, course_section_id, status);
