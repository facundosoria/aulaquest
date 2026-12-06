-- V20261010133537: HU82 - la correccion manual vence a la vez que el intento en el motor.
--
-- El motor (G09-HU28) cierra sin veredicto un intento teorico entregado cuando pasan
-- app.correction.deadline-hours.theoretical horas (72, corridas) desde la entrega. Desde
-- ese momento descarta cualquier nota que le mandemos, asi que aca la correccion tiene que
-- vencer igual: si no, el profesor corrige y el alumno ve una nota que el motor no tomo.
--
-- 1. EXPIRED entra en la tabla de referencia de HU33 con un INSERT aditivo
--    (CONTRIBUTING.md, seccion 8), sin tocar la lista de nadie.
INSERT INTO teoricos.evaluation_statuses (code) VALUES ('EXPIRED')
    ON CONFLICT (code) DO NOTHING;

-- 2. El plazo que manda el motor al abrir el intento (pedido 1 al G09). Es opcional: sin el,
--    se usa el respaldo de app.correction.manual-deadline.hours. El rango es el mismo que
--    valida el pedido; es un limite fijo del contrato, no un conjunto que se amplie, asi que
--    va en un CHECK y no en una tabla de referencia.
ALTER TABLE teoricos.draft_attempt ADD COLUMN IF NOT EXISTS correction_deadline_hours INTEGER;
ALTER TABLE teoricos.draft_attempt ADD CONSTRAINT ck_draft_attempt_correction_deadline_hours
    CHECK (correction_deadline_hours IS NULL OR correction_deadline_hours BETWEEN 1 AND 720);

-- 3. Cuando vence la correccion de una entrega PENDING, y cuando el motor nos aviso que la
--    vencio el (CHALLENGE_ABORTED con closureReason EXPIRED). CI-76: timestamptz.
--    Sin backfill: el grupo acordo que no hay datos que conservar en ningun entorno y la base
--    se recrea al desplegar. Una PENDING sin vencimiento no vence por el barrido; la cierra
--    el aviso del motor.
ALTER TABLE teoricos.evaluation ADD COLUMN IF NOT EXISTS correction_due_at TIMESTAMPTZ;
ALTER TABLE teoricos.evaluation ADD COLUMN IF NOT EXISTS engine_expired_at TIMESTAMPTZ;

-- El barrido busca las PENDING ya vencidas y la cola de cada profesor las excluye: el indice
-- parcial guarda solo lo que espera nota, que es poco frente a todas las evaluaciones.
CREATE INDEX IF NOT EXISTS idx_evaluation_correction_due
    ON teoricos.evaluation (correction_due_at)
    WHERE status = 'PENDING' AND deleted_at IS NULL;
