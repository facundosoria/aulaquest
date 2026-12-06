-- V20261003013728: Registrar el tipo OPEN_ANSWER (HU13) en la tabla de referencia.
--
-- INSERT aditivo, nunca pisa lo que agregan otras ramas en paralelo (ver
-- V20260924120000__item_types_reference_table). Sin esta fila, el FK
-- fk_item_versions_type rechazaria persistir una version de item de tipo
-- OPEN_ANSWER.
--
-- No se agrega ninguna columna para marcar la correccion humana: se deriva del
-- tipo (D4), asi que no hay un dato que pueda quedar desalineado con el tipo.
-- CONVERSATION y STRUCTURED_DEBATE no entran a proposito: son tipos diferidos
-- que el servicio rechaza antes de persistir (HU13, CA2).
INSERT INTO teoricos.item_types (code) VALUES ('OPEN_ANSWER')
ON CONFLICT (code) DO NOTHING;
