-- V20261016120000: que hace el motor al vencer el plazo de un intento (HU102).
--
-- El motor (G09) manda on_time_limit al abrir el intento, junto con closes_at: SUBMIT
-- entrega lo guardado, MARK_LATE deja entregar tarde y CLOSE cierra sin entrega. Con el
-- valor guardado, el servicio decide si acepta una entrega despues del plazo sin esperar
-- a ATTEMPT_EXPIRED, que llega unos 30 segundos despues.
--
-- Tabla de referencia y no un CHECK, como quiz_modes (V20261008124522): el conjunto es
-- del motor y sumar un valor es un INSERT aditivo (CONTRIBUTING.md, seccion 8). Los
-- permisos del usuario de aplicacion salen de ALTER DEFAULT PRIVILEGES (V2).
--
-- Opcional: un intento abierto antes de este cambio, o uno que el motor abre sin el
-- campo, queda en NULL y conserva el comportamiento anterior.

CREATE TABLE IF NOT EXISTS teoricos.on_time_limits (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.on_time_limits (code) VALUES
    ('SUBMIT'),
    ('MARK_LATE'),
    ('CLOSE')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.draft_attempt
    ADD COLUMN IF NOT EXISTS on_time_limit VARCHAR(16);

ALTER TABLE teoricos.draft_attempt
    ADD CONSTRAINT fk_draft_attempt_on_time_limit
        FOREIGN KEY (on_time_limit) REFERENCES teoricos.on_time_limits (code);
