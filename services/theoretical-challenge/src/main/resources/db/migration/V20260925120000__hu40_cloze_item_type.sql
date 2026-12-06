-- V20260925120000: Registrar el tipo CLOZE (HU40) en la tabla de referencia.
--
-- INSERT aditivo, nunca pisa lo que agregan otras ramas en paralelo (ver
-- V20260924120000__item_types_reference_table). Sin esta fila, el FK
-- fk_item_versions_type rechazaria persistir una version de item de tipo CLOZE.
INSERT INTO teoricos.item_types (code) VALUES ('CLOZE')
ON CONFLICT (code) DO NOTHING;
