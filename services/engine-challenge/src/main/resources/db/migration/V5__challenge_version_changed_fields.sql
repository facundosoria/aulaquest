-- G09-HU06: auditoria de versiones del desafio.
-- changed_fields lista los campos de la definicion que cambiaron respecto de
-- la version anterior (nombres del enum VersionedField separados por coma).
-- Queda NULL en la version 1. El autor y la fecha de cada version ya estaban
-- en created_by / created_at (V1).

ALTER TABLE challenge_version
    ADD COLUMN changed_fields VARCHAR(255);
