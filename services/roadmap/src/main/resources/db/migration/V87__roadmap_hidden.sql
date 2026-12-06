-- Ocultar roadmap: oculto, sigue visible y editable para el staff; el alumno no lo
-- lista ni entra. Reversible (a diferencia del archivado, que es baja lógica).
-- SQL común a PostgreSQL y H2.
ALTER TABLE roadmap ADD COLUMN hidden BOOLEAN DEFAULT FALSE NOT NULL;
