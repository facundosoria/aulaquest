-- Archivos adjuntos de una seccion (PDF, documentos, planillas, imagenes).
--
-- Los bytes viven en el object storage (Garage); aca solo se guarda el
-- registro. La subida es en dos pasos porque el navegador sube directo al
-- storage: el backend crea la fila en PENDING al emitir la URL firmada, y la
-- pasa a READY recien cuando verifica el objeto en el storage. Una fila que
-- queda en PENDING (subida abandonada) la barre un job.
CREATE TABLE section_file (
    id UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    course_section_id UUID NOT NULL REFERENCES course_section(id),
    object_key VARCHAR(255) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(150) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'READY')),
    created_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_user UUID,
    last_updated_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_updated_user UUID
);

-- La key la genera el backend y nunca se repite.
CREATE UNIQUE INDEX uq_section_file_object_key ON section_file (object_key);

-- Listado de los archivos de una seccion.
CREATE INDEX idx_section_file_section ON section_file (course_section_id, status);

-- El job de limpieza busca los PENDING viejos.
CREATE INDEX idx_section_file_status_created ON section_file (status, created_datetime);

-- Auditoria generica (misma estrategia que V2).
CREATE TABLE section_file_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);

CREATE TRIGGER trg_section_file_audit
    AFTER INSERT OR UPDATE OR DELETE ON section_file
    FOR EACH ROW EXECUTE FUNCTION audit_operational_row();
