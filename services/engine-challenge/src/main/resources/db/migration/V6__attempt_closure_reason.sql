-- G09-HU10: motivo de cierre sin veredicto (vencimiento, cancelacion, abandono).
-- Queda NULL cuando el intento cierra con veredicto normal.

ALTER TABLE attempt
    ADD COLUMN closure_reason VARCHAR(255);
