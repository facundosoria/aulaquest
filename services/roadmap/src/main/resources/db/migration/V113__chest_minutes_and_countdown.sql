-- Preserve existing hour-based settings while allowing minute precision.
ALTER TABLE chest_config ADD COLUMN cooldown_minutes INT NOT NULL DEFAULT 0;
ALTER TABLE chest_config ADD COLUMN expiration_minutes INT NOT NULL DEFAULT 0;
ALTER TABLE chest_config ADD COLUMN show_countdown BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE chest_config ADD CONSTRAINT ck_chest_cooldown_minutes CHECK (cooldown_minutes BETWEEN 0 AND 59);
ALTER TABLE chest_config ADD CONSTRAINT ck_chest_expiration_minutes CHECK (expiration_minutes BETWEEN 0 AND 59);
