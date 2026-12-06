-- Pasar al ingles las columnas y los valores guardados que son nuestros (CONTRIBUTING §9).
-- Cada CHECK se saca antes de mover las filas: con el CHECK puesto, el valor nuevo no entra.

-- 1. Outbox. Los estados son un conjunto fijo que ninguna HU amplia, asi que el CHECK
--    se reemplaza en vez de pasar a tabla de referencia.
ALTER TABLE teoricos.outbox_event RENAME COLUMN topic_destino TO destination_topic;
ALTER TABLE teoricos.outbox_event RENAME COLUMN intentos TO attempts;

ALTER TABLE teoricos.outbox_event DROP CONSTRAINT ck_outbox_event_status;
UPDATE teoricos.outbox_event
   SET status = CASE status WHEN 'PENDIENTE' THEN 'PENDING'
                            WHEN 'PUBLICADO' THEN 'PUBLISHED'
                            WHEN 'FALLIDO'   THEN 'FAILED' END;
ALTER TABLE teoricos.outbox_event ADD CONSTRAINT ck_outbox_event_status
    CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'));

-- 2. Estados de la evaluacion, sobre la tabla de referencia de HU33. La FK no tiene
--    ON UPDATE CASCADE: primero los codigos nuevos, despues las filas, al final se
--    borran los viejos. ck_evaluation_item_points nombra el estado pendiente, asi que
--    se recrea con el nombre nuevo.
INSERT INTO teoricos.evaluation_statuses (code) VALUES ('NO_ANSWERS'), ('PENDING')
    ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.evaluation_item DROP CONSTRAINT ck_evaluation_item_points;

UPDATE teoricos.evaluation
   SET status = CASE status WHEN 'SIN_CORRECCION' THEN 'NO_ANSWERS'
                            WHEN 'PENDIENTE'      THEN 'PENDING' END
 WHERE status IN ('SIN_CORRECCION', 'PENDIENTE');
UPDATE teoricos.evaluation_item SET status = 'PENDING' WHERE status = 'PENDIENTE';

ALTER TABLE teoricos.evaluation_item ADD CONSTRAINT ck_evaluation_item_points CHECK (
    (status = 'PENDING' AND points_obtained IS NULL)
    OR (status <> 'PENDING' AND points_obtained IS NOT NULL
        AND points_obtained >= -points_assigned AND points_obtained <= points_assigned)
);

DELETE FROM teoricos.evaluation_statuses WHERE code IN ('SIN_CORRECCION', 'PENDIENTE');

-- 3. Modo de correccion. Son dos valores fijos del contrato con el Motor (CI-73) que
--    ninguna HU amplia: se reemplazan los CHECK en vez de pasar a tabla de referencia.
ALTER TABLE teoricos.contents   DROP CONSTRAINT ck_contents_correction;
ALTER TABLE teoricos.evaluation DROP CONSTRAINT ck_evaluation_correction;

UPDATE teoricos.contents
   SET correction = CASE correction WHEN 'INMEDIATA' THEN 'IMMEDIATE'
                                    WHEN 'DIFERIDA'  THEN 'DEFERRED' END;
UPDATE teoricos.evaluation
   SET correction = CASE correction WHEN 'INMEDIATA' THEN 'IMMEDIATE'
                                    WHEN 'DIFERIDA'  THEN 'DEFERRED' END;

ALTER TABLE teoricos.contents   ADD CONSTRAINT ck_contents_correction
    CHECK (correction IN ('IMMEDIATE', 'DEFERRED'));
ALTER TABLE teoricos.evaluation ADD CONSTRAINT ck_evaluation_correction
    CHECK (correction IN ('IMMEDIATE', 'DEFERRED'));
