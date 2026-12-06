-- D-H: el profesor puede fijar la nota total de un intento ya corregido. Es una revision mas de
-- grade_rectification con un origen propio; el origen es una fila de la tabla de referencia.
INSERT INTO teoricos.rectification_origin (code) VALUES ('TOTAL_ADJUSTMENT')
ON CONFLICT (code) DO NOTHING;
