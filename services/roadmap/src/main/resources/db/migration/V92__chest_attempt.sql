-- Intentos del minijuego del cofre: el servidor guarda el reparto y decide la victoria.
-- Su id es el attempt_id que recibe Accounting, único en toda la plataforma, y por eso un
-- reintento del crédito nunca duplica el premio (tpi-accounting#417).
-- cards queda NULL hasta que el alumno empieza: la vista previa no depende del reparto.
-- Es una tabla de tenant: la organización es obligatoria y la pasa siempre la aplicación.
CREATE TABLE chest_attempt (
    id               UUID          PRIMARY KEY,
    organization_id  UUID          NOT NULL,
    course_cohort_id UUID          NOT NULL,
    student_id       UUID          NOT NULL,
    state            VARCHAR(16)   NOT NULL,
    cards            VARCHAR(255),
    first_index      SMALLINT,
    second_index     SMALLINT,
    reward_status    VARCHAR(16)   NOT NULL,
    reward_amount    NUMERIC(12, 2),
    ledger_entry_id  VARCHAR(64),
    balance_after    NUMERIC(14, 2),
    resolved_at      TIMESTAMP WITH TIME ZONE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_chest_attempt_state CHECK (state IN ('READY', 'DEALT', 'FIRST', 'WON', 'LOST')),
    CONSTRAINT ck_chest_attempt_reward_status CHECK (reward_status IN ('NONE', 'PENDING', 'CONFIRMED', 'FAILED'))
);
CREATE INDEX ix_chest_attempt_student ON chest_attempt (organization_id, course_cohort_id, student_id);
-- El job de reintentos recorre solo los premios pendientes, que son muy pocos.
CREATE INDEX ix_chest_attempt_reward_status ON chest_attempt (reward_status, resolved_at);
