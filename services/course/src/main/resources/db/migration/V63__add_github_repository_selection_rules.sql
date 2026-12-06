-- Seleccion del contenido de un GITHUB_REPO: el docente elige que archivos y
-- carpetas del repositorio ve el alumno antes de publicarlo.
--
-- Cada regla es una ruta del repositorio (un archivo o una carpeta con todo lo
-- que tiene adentro). Sin reglas se publica el repositorio entero. Con reglas
-- INCLUDE solo entra lo incluido, y una regla EXCLUDE saca lo que nombra aunque
-- este dentro de algo incluido. Se guardan para que el refresh vuelva a
-- aplicarlas al nuevo commit; el arbol guardado sigue siendo lo unico que el
-- alumno puede abrir.
CREATE TABLE course_content_repository_rule (
    id UUID PRIMARY KEY,
    course_content_id UUID NOT NULL REFERENCES course_content(id) ON DELETE CASCADE,
    rule_type VARCHAR(10) NOT NULL CHECK (rule_type IN ('INCLUDE', 'EXCLUDE')),
    path VARCHAR(512) NOT NULL,
    CONSTRAINT uq_repository_rule UNIQUE (course_content_id, rule_type, path)
);

CREATE INDEX idx_repository_rule_content ON course_content_repository_rule (course_content_id);
