-- V8: Los puntajes del contenido pasan a decimal fijo y la suma se fija en 100 (CI-69).
--
-- V6 los modelo como INT porque el contrato decia "puntajes enteros". La revision
-- del 2026-09-16 lo cambio: admiten 2 decimales, porque la catedra pide que el
-- profesor tenga todas las opciones y 33,33 + 33,33 + 33,34 es un reparto valido
-- entre tres preguntas. Con enteros ese caso no existe.
--
-- NUMERIC(5,2) y no coma flotante: un contenido cuyos puntajes suman 99.99999998
-- se rechazaria al guardar por un error de representacion, no por un error del
-- profesor. Con decimal fijo, 33.33 + 33.33 + 33.34 da exactamente 100.00.
--
-- El 5 de NUMERIC(5,2) no es decorativo: son 3 digitos enteros y 2 decimales, y
-- hacen falta los tres para que entre 100.00. Con NUMERIC(4,2) el tope es 99.99 y
-- un contenido perfecto no se puede guardar.
--
-- La suma exacta de 100 la fija la aplicacion y no un CHECK: una restriccion de
-- tabla no puede sumar las filas hijas. Lo que si queda en la base es que ningun
-- puntaje sea cero o negativo, y que el total sea exactamente 100.

ALTER TABLE teoricos.contents
    DROP CONSTRAINT IF EXISTS ck_contents_total_points;

ALTER TABLE teoricos.contents
    ALTER COLUMN total_points TYPE NUMERIC(5,2);

ALTER TABLE teoricos.contents
    ADD CONSTRAINT ck_contents_total_points CHECK (total_points = 100.00);

ALTER TABLE teoricos.content_items
    DROP CONSTRAINT IF EXISTS ck_content_items_points;

ALTER TABLE teoricos.content_items
    ALTER COLUMN points TYPE NUMERIC(5,2);

ALTER TABLE teoricos.content_items
    ADD CONSTRAINT ck_content_items_points CHECK (points > 0);
