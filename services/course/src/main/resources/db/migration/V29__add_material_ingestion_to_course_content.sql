-- Ingesta de material para el tutor con IA (Tema 07, llm-service).
--
-- Al confirmar un archivo se guarda el SHA-256 de lo que quedo en el storage. Un
-- PDF ademas se anuncia por Kafka (COURSE_MATERIAL_PUBLISHED) y queda PENDING
-- hasta que llm-service responde INDEXED o FAILED (con el motivo). Los links,
-- los videos y los archivos que no son PDF no se anuncian: indexing_status NULL.
--
-- La auditoria (V2) guarda la fila entera, asi que no necesita columnas nuevas.
ALTER TABLE course_content ADD COLUMN content_hash VARCHAR(64);
ALTER TABLE course_content ADD COLUMN indexing_status VARCHAR(20);
ALTER TABLE course_content ADD COLUMN indexing_failure_reason VARCHAR(40);
ALTER TABLE course_content ADD COLUMN indexing_updated_datetime TIMESTAMP;

ALTER TABLE course_content ADD CONSTRAINT ck_course_content_indexing_status
    CHECK (indexing_status IS NULL OR indexing_status IN ('PENDING', 'INDEXED', 'FAILED'));
