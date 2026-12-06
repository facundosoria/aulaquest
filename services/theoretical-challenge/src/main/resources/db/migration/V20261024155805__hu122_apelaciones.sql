-- V20261024155805: HU122 - apelacion de la nota de una pregunta abierta.
--
-- El alumno apela una pregunta abierta ya corregida dentro de los 7 dias desde que se completo la
-- nota de la entrega; el docente la mantiene (UPHELD) o la modifica (MODIFIED), siempre con una
-- respuesta. La nota nueva no se guarda aca: viaja por la recorreccion de HU34 y, si el motor ya
-- tiene la nota, por la rectificacion de HU54. Esta tabla es el registro de la apelacion.
--
-- CI-69: NUMERIC(5, 2) de 0 a 100. CI-76: timestamptz. HU20: baja logica, nada se borra.
-- No hace falta GRANT: V2 dejo ALTER DEFAULT PRIVILEGES para el usuario de la app.

-- 1. Estados como tabla de referencia y no un CHECK (CONTRIBUTING.md, seccion 8).
--    PENDING:  el alumno apelo y el docente todavia no resolvio.
--    UPHELD:   el docente mantuvo la nota.
--    MODIFIED: el docente cambio la nota.
CREATE TABLE IF NOT EXISTS teoricos.appeal_statuses (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.appeal_statuses (code) VALUES
    ('PENDING'),
    ('UPHELD'),
    ('MODIFIED')
ON CONFLICT (code) DO NOTHING;

-- 2. La apelacion. El id es al azar: el docente la ve sin saber de que alumno es (HU56, CI-75).
--    student_id es el del gateway y solo sirve para que el alumno vea las suyas.
CREATE TABLE IF NOT EXISTS teoricos.grade_appeal (
    id                   UUID          PRIMARY KEY,
    manual_correction_id UUID          NOT NULL REFERENCES teoricos.manual_correction (id) ON DELETE RESTRICT,
    student_id           VARCHAR(64)   NOT NULL,
    reason               TEXT          NOT NULL,
    status               VARCHAR(16)   NOT NULL REFERENCES teoricos.appeal_statuses (code),
    previous_points      NUMERIC(5, 2) NOT NULL,
    new_points           NUMERIC(5, 2),
    teacher_response     TEXT,
    resolved_by          VARCHAR(64),
    created_at           TIMESTAMPTZ   NOT NULL,
    resolved_at          TIMESTAMPTZ,
    deleted_at           TIMESTAMPTZ,
    CONSTRAINT ck_grade_appeal_reason
        CHECK (char_length(trim(reason)) > 0 AND char_length(reason) <= 1000),
    CONSTRAINT ck_grade_appeal_response
        CHECK (teacher_response IS NULL OR char_length(teacher_response) <= 2000),
    CONSTRAINT ck_grade_appeal_previous_points
        CHECK (previous_points >= 0 AND previous_points <= 100),
    CONSTRAINT ck_grade_appeal_new_points
        CHECK (new_points IS NULL OR (new_points >= 0 AND new_points <= 100)),
    -- Pendiente: nada de la resolucion. Resuelta: respuesta de al menos 5 caracteres sin espacios en los bordes
    -- (es el motivo de la recorreccion, HU34-CA2), autor y fecha.
    CONSTRAINT ck_grade_appeal_resolution
        CHECK ((status = 'PENDING' AND teacher_response IS NULL AND resolved_by IS NULL AND resolved_at IS NULL
                    AND new_points IS NULL)
            OR (status <> 'PENDING' AND teacher_response IS NOT NULL AND char_length(trim(teacher_response)) >= 5
                    AND resolved_by IS NOT NULL AND resolved_at IS NOT NULL)),
    -- Solo una modificacion trae puntaje nuevo.
    CONSTRAINT ck_grade_appeal_new_points_by_status
        CHECK ((status = 'MODIFIED') = (new_points IS NOT NULL))
);

-- 3. Una sola apelacion activa por pregunta de cada intento: la base lo garantiza aunque dos
--    pedidos lleguen a la vez.
CREATE UNIQUE INDEX IF NOT EXISTS uq_grade_appeal_correction
    ON teoricos.grade_appeal (manual_correction_id) WHERE deleted_at IS NULL;

-- 4. La bandeja del docente: las pendientes, de la mas vieja a la mas nueva.
CREATE INDEX IF NOT EXISTS ix_grade_appeal_pending
    ON teoricos.grade_appeal (created_at) WHERE status = 'PENDING' AND deleted_at IS NULL;

COMMENT ON TABLE teoricos.grade_appeal IS
    'Apelacion del alumno a la nota de una pregunta abierta (HU122); la nota nueva va por HU34/HU54.';
COMMENT ON COLUMN teoricos.grade_appeal.previous_points IS
    'Puntaje de la pregunta al apelar, sobre 100.';
COMMENT ON TABLE teoricos.appeal_statuses IS
    'Estados validos de una apelacion (HU122).';
