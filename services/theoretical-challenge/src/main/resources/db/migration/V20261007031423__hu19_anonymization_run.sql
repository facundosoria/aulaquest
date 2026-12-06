-- V20261007031423: HU19 - registro de cada ejecucion de la anonimizacion del registro academico.
--
-- La HU pide dejar registrado quien ejecuto el proceso, cuando y sobre que alumnos. Lo
-- ultimo no se guarda (D12): si una ejecucion anonimiza a un solo alumno y la tabla guarda
-- su id original, alcanza con cruzar esta fila con la base para reconstruir el vinculo que
-- el proceso acaba de cortar, y eso rompe el CA3. Por eso solo hay conteos.
--
-- Tampoco se guarda el codigo nuevo de cada alumno: seria la tabla de correspondencia que la
-- HU prohibe explicitamente (Seguridad: "no va a existir en ningun lado una tabla que relacione
-- el identificador viejo con el nuevo").
--
-- executed_by es el ADMIN que trajo el gateway (X-User-Id), no un alumno: la HU lo pide como
-- dato obligatorio. retention_years guarda el plazo vigente al ejecutar (D13), porque la
-- property puede cambiar y un registro viejo tiene que seguir diciendo con que regla se hizo.
--
-- Una ejecucion rechazada con 409 no deja fila: no anonimizo nada, y la transaccion entera
-- se revierte. Esa la cuentan la metrica y el log.
--
-- CI-76: timestamptz. HU20 y D10: deleted_at aunque la fila nunca se de de baja.
-- No hace falta GRANT: V2 dejo ALTER DEFAULT PRIVILEGES para el usuario de la app.
CREATE TABLE IF NOT EXISTS teoricos.anonymization_run (
    id                   UUID            PRIMARY KEY,
    executed_by          VARCHAR(64)     NOT NULL,
    executed_at          TIMESTAMPTZ     NOT NULL,
    retention_years      INTEGER         NOT NULL,
    requested_students   INTEGER         NOT NULL,
    anonymized_students  INTEGER         NOT NULL,
    anonymized_attempts  INTEGER         NOT NULL,
    deleted_at           TIMESTAMPTZ,
    CONSTRAINT ck_anonymization_run_retention CHECK (retention_years >= 1),
    CONSTRAINT ck_anonymization_run_counts CHECK (
        requested_students >= 0
        AND anonymized_students >= 0
        AND anonymized_attempts >= 0
        AND anonymized_students <= requested_students
        AND anonymized_attempts >= anonymized_students)
);

-- El historial se lee de la ejecucion mas nueva a la mas vieja; el indice parcial solo guarda
-- las filas activas, que son las que lista el endpoint.
CREATE INDEX IF NOT EXISTS idx_anonymization_run_executed_at
    ON teoricos.anonymization_run (executed_at DESC, id DESC) WHERE deleted_at IS NULL;

-- La anonimizacion busca y reemplaza por student_id en draft_attempt. Hoy esa columna no tiene
-- indice: las consultas del borrador entran por delivery_id. Sin esto, cada alumno de un lote
-- recorre la tabla entera.
CREATE INDEX IF NOT EXISTS idx_draft_attempt_student_id
    ON teoricos.draft_attempt (student_id);
