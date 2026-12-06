-- Goals: optional icon of an EXTERNAL benefit (NULL means no icon chosen).
BEGIN;
ALTER TABLE goal ADD COLUMN IF NOT EXISTS external_benefit_icon VARCHAR(32);
COMMIT;
