-- Insignias por curso: el profesor puede apagar una insignia del sistema en su curso.
-- Una fila = esa insignia está apagada en esa cohorte: deja de otorgarse y no aparece entre las
-- pendientes de los alumnos, pero lo ya otorgado se conserva (DEC-005). Volver a activarla borra la fila.
-- Solo se apagan insignias del sistema; una del profesor se da de baja (T-30.2).
-- Es una tabla de tenant: la organización es obligatoria y la pasa siempre la aplicación; la base arranca vacía.
CREATE TABLE course_badge_exclusion (
    id               UUID          PRIMARY KEY,
    organization_id  UUID          NOT NULL,
    course_cohort_id UUID          NOT NULL,
    badge_id         UUID          NOT NULL REFERENCES badge (id),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_course_badge_exclusion UNIQUE (organization_id, course_cohort_id, badge_id)
);
CREATE INDEX ix_course_badge_exclusion_organization_course
    ON course_badge_exclusion (organization_id, course_cohort_id);
CREATE INDEX ix_course_badge_exclusion_badge ON course_badge_exclusion (badge_id);
