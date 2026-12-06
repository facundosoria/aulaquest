-- HU-252: Estado de disponibilidad de desafíos obligatorios y opcionales por alumno y cohorte (Tema 11).
-- Almacena el último conteo emitido para deduplicar eventos en el bus.
CREATE TABLE student_mandatory_availability (
    id UUID PRIMARY KEY,
    course_cohort_id UUID NOT NULL,
    student_id UUID NOT NULL,
    mandatory_completed_count INTEGER NOT NULL,
    mandatory_available_count INTEGER NOT NULL,
    optional_available_count INTEGER NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_student_mandatory_availability UNIQUE (course_cohort_id, student_id)
);

CREATE INDEX idx_student_mandatory_availability_cohort ON student_mandatory_availability (course_cohort_id);
