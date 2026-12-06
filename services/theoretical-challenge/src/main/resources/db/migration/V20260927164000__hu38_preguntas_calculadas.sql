-- V20260927164000: Preguntas calculadas (HU38): sus tres tipos y el sorteo de
-- variables de cada intento.
--
-- item_types.code e item_versions.type pasan de 20 a 40 caracteres:
-- CALCULATED_MULTIPLE_CHOICE tiene 26 y no entraba. En H2 no se notaba porque
-- Hibernate crea la columna del enum como ENUM nativo e ignora el largo; en
-- Postgres el INSERT fallaba y la app no arrancaba. Ampliar un VARCHAR no
-- reescribe la tabla, y repetir este ALTER con el mismo largo no hace nada:
-- otra rama con nombres largos (HU39) puede traer el mismo sin pisarse.
ALTER TABLE teoricos.item_types
    ALTER COLUMN code TYPE VARCHAR(40);

ALTER TABLE teoricos.item_versions
    ALTER COLUMN type TYPE VARCHAR(40);

-- Aditivo sobre la tabla de referencia de V20260924120000: no se toca un CHECK.
INSERT INTO teoricos.item_types (code) VALUES
    ('CALCULATED'),
    ('CALCULATED_MULTIPLE_CHOICE'),
    ('CALCULATED_SIMPLE')
ON CONFLICT (code) DO NOTHING;

-- Los valores sorteados de cada pregunta calculada en cada intento. El alumno ve
-- estos valores y la correccion recalcula la formula con estos mismos: no se
-- vuelve a sortear nunca (HU38-CA3).
--
-- No se guarda el resultado esperado: se recalcula con la formula del criterion,
-- asi no hay un NUMERIC que desborde ni dos fuentes de verdad para el mismo dato.
-- options son las opciones ya mezcladas que vio el alumno en la opcion multiple;
-- null en las variantes de respuesta libre.
--
-- Las dos claves foraneas evitan filas huerfanas, igual que V20260927100000: un
-- sorteo solo existe para un intento abierto y una version de pregunta reales.
CREATE TABLE IF NOT EXISTS teoricos.calculated_item_draw (
    id              UUID        NOT NULL PRIMARY KEY,
    delivery_id     UUID        NOT NULL,
    item_version_id BIGINT      NOT NULL,
    variable_values JSONB       NOT NULL,
    options         JSONB,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_calculated_draw_delivery_item UNIQUE (delivery_id, item_version_id),
    CONSTRAINT fk_calculated_draw_attempt
        FOREIGN KEY (delivery_id) REFERENCES teoricos.draft_attempt (delivery_id),
    CONSTRAINT fk_calculated_draw_item_version
        FOREIGN KEY (item_version_id) REFERENCES teoricos.item_versions (id)
);

-- El UNIQUE ya indexa por delivery_id; la otra clave foranea no tiene indice propio.
CREATE INDEX IF NOT EXISTS ix_calculated_draw_item_version_id
    ON teoricos.calculated_item_draw (item_version_id);
