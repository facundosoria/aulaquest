-- Re-analisis de la sugerencia: un re-analisis que termina en not_applied (el Tema 07 no aplico IA, por
-- ejemplo porque el curso la apago despues del pedido) no descuenta del tope (contrato comun, 2026-11-10).
--
-- reanalysis_count deja de numerar la clave de idempotencia: es lo que se descuenta del tope, y un
-- not_applied lo devuelve. Si la clave siguiera saliendo de ese numero, el pedido siguiente reusaria
-- evaluation_item:{id}:reanalysis:{n} y el Tema 07 repetiria el resultado guardado de esa clave.
-- reanalysis_sequence numera la clave: solo sube, asi ningun n se reusa.
--
-- Las filas que ya tienen re-analisis empiezan con la secuencia igual a la cuenta: hasta hoy cada
-- pedido descontaba uno, asi que su ultima clave es esa.
ALTER TABLE teoricos.manual_correction
    ADD COLUMN IF NOT EXISTS reanalysis_sequence INTEGER NOT NULL DEFAULT 0;

UPDATE teoricos.manual_correction
SET reanalysis_sequence = reanalysis_count
WHERE reanalysis_count > 0;

-- La secuencia nunca queda por debajo de lo que se desconto del tope.
ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_reanalysis_sequence
    CHECK (reanalysis_sequence >= reanalysis_count);
