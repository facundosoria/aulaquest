-- D-01: cada nodo elige cómo combinar sus prerrequisitos (todos/AND o
-- alguno/OR). Por defecto AND, que es el comportamiento ya implementado.
ALTER TABLE node ADD COLUMN prerequisite_mode VARCHAR(10) NOT NULL DEFAULT 'AND';
