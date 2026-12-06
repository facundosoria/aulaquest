-- V20260928100000: Tipos de arrastrar y soltar (HU39): marcadores y sobre
-- imagen.
--
-- Aditivo sobre la tabla de referencia de V20260924120000: un INSERT por
-- tipo nuevo, sin tocar los ocho valores existentes ni pelear con otras
-- ramas que agreguen tipos en paralelo (ver el Javadoc de esa migracion).

INSERT INTO teoricos.item_types (code) VALUES
    ('DRAG_AND_DROP_MARKERS'),
    ('DRAG_AND_DROP_IMAGE')
ON CONFLICT (code) DO NOTHING;
