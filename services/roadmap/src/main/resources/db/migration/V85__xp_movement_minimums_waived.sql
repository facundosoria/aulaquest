-- Extensión aditiva del contrato Motor/Roadmap: el profesor puede dispensar los mínimos obligatorios
-- de un intento al rectificar su nota. required_minimums_met sigue guardando el dato original.
-- Sin backfill: las filas existentes quedan en null (el emisor no informó la dispensa).
ALTER TABLE xp_movement ADD COLUMN minimums_waived BOOLEAN;
