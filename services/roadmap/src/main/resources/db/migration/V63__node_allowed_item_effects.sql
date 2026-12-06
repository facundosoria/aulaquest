-- Efectos de ítem permitidos por nodo (HU-65, T-41.2): lista separada por coma.
-- NULL = sin override (decide Motor sobre la versión anclada del desafío);
-- cadena vacía = el docente no permite ninguno.
ALTER TABLE node
    ADD COLUMN allowed_item_effects VARCHAR(128);
