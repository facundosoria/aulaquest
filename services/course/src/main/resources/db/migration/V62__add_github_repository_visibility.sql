-- Contenido GITHUB_REPO de un repositorio privado.
--
-- El docente publica un repositorio privado con un token de solo lectura que no
-- se guarda: con ese token se baja el commit una sola vez y sus archivos quedan
-- en el storage. repository_private dice que esos archivos solo se leen de ahi,
-- porque GitHub no los entrega sin token.
ALTER TABLE course_content ADD COLUMN repository_private BOOLEAN;

UPDATE course_content SET repository_private = FALSE WHERE content_kind = 'GITHUB_REPO';

-- Se reemplaza el CHECK de V58 para sumar la columna nueva.
ALTER TABLE course_content DROP CONSTRAINT ck_course_content_repository;
ALTER TABLE course_content ADD CONSTRAINT ck_course_content_repository CHECK (
    (content_kind = 'GITHUB_REPO'
        AND repository_owner IS NOT NULL AND repository_name IS NOT NULL
        AND repository_ref IS NOT NULL AND repository_commit_sha IS NOT NULL
        AND repository_tree_truncated IS NOT NULL AND repository_private IS NOT NULL)
    OR
    (content_kind <> 'GITHUB_REPO'
        AND repository_owner IS NULL AND repository_name IS NULL
        AND repository_ref IS NULL AND repository_commit_sha IS NULL
        AND repository_description IS NULL AND repository_tree_truncated IS NULL
        AND repository_private IS NULL)
);
