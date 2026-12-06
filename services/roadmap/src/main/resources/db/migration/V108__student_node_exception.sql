-- Excepción por alumno sobre un nodo: reabre un desafío a UN alumno con una fecha de cierre
-- propia y/o intentos permitidos propios (reemplazan los del nodo). Roadmap decide la ventana y la comunica al Motor por el gate.
-- Baja lógica como el resto (RF-NFR-01). La restricción única incluye las filas dadas de baja:
-- guardar de nuevo restaura la fila en vez de insertar, como course_mentor.
CREATE TABLE student_node_exception (
    id               UUID                     PRIMARY KEY,
    course_cohort_id UUID                     NOT NULL,
    node_id          UUID                     NOT NULL,
    student_id       UUID                     NOT NULL,
    available_until  TIMESTAMP WITH TIME ZONE,
    allowed_retries  INT,
    note             VARCHAR(500),
    created_by       UUID                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by       UUID                     NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_student_node_exception UNIQUE (node_id, student_id),
    CONSTRAINT ck_student_node_exception_retries CHECK (allowed_retries IS NULL OR allowed_retries >= 0),
    CONSTRAINT ck_student_node_exception_not_empty CHECK (available_until IS NOT NULL OR allowed_retries IS NOT NULL)
);
