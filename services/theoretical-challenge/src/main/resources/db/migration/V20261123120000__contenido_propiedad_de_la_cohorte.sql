-- F-01: el contenido teorico pasa a tener dueno: la cohorte del desafio o el profesor.
--
-- Un desafio publicado en una cohorte deja de pertenecer al profesor que lo compuso y pasa a pertenecer a la
-- cohorte: lo edita el cuerpo docente asignado y no aparece en "Mis cuestionarios" de un profesor. Un desafio
-- sin cohorte (o el banco personal) sigue siendo del profesor autor.
--
-- La migracion es aditiva y deja las columnas nuevas en NULL a proposito:
--   * las filas legacy se backfillean como TEACHER/autor, que es el comportamiento que ya tenian, asi que
--     ninguna lectura ni autorizacion cambia por la migracion;
--   * una fila sin owner_id (autor legacy que no es UUID) se sigue leyendo por su author_id, igual que antes.
-- La adopcion COHORT ocurre recien cuando se compone o se copia contenido nuevo.
--
-- challenge_id ya existe desde HU64: se repite con IF NOT EXISTS para que la migracion sea idempotente sobre
-- una base creada antes de esa historia.
--
-- CI-76: timestamptz. Los permisos del usuario de la app salen de ALTER DEFAULT PRIVILEGES (V2).

ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS challenge_id UUID;
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS owner_type VARCHAR(16);
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS owner_id UUID;
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS created_by UUID;
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS last_edited_by UUID;
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS source_challenge_id UUID;
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS source_version VARCHAR(100);
ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS source_author_id UUID;

-- Las filas anteriores a F-01 conservan el comportamiento que ya tenian: dueno TEACHER y autor como owner.
UPDATE teoricos.contents
   SET owner_type = 'TEACHER'
 WHERE owner_type IS NULL;

UPDATE teoricos.contents
   SET owner_id = author_id::uuid
 WHERE owner_id IS NULL
   AND author_id ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$';

UPDATE teoricos.contents
   SET created_by = owner_id
 WHERE created_by IS NULL;

UPDATE teoricos.contents
   SET last_edited_by = created_by
 WHERE last_edited_by IS NULL;

ALTER TABLE teoricos.contents
    DROP CONSTRAINT IF EXISTS ck_contents_owner_type;
ALTER TABLE teoricos.contents
    ADD CONSTRAINT ck_contents_owner_type CHECK (owner_type IS NULL OR owner_type IN ('COHORT', 'TEACHER'));

-- "Mis cuestionarios" filtra por organizacion y dueno; el listado del curso sigue usando course_cohort_id.
CREATE INDEX IF NOT EXISTS idx_contents_organization_owner
    ON teoricos.contents (organization_id, owner_type, owner_id, created_at DESC);

-- F-01: la copia con cohorte destino guarda a que cohorte se copio. Nullable para las copias anteriores y para
-- las copias al banco personal de un profesor, que ya tenian como destino el target_professor_id.
ALTER TABLE teoricos.content_copies ADD COLUMN IF NOT EXISTS destination_course_cohort_id UUID;
