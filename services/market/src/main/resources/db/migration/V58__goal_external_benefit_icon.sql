-- Optional icon chosen by the professor for an EXTERNAL goal benefit. NULL means no icon chosen.
ALTER TABLE goal ADD COLUMN IF NOT EXISTS external_benefit_icon VARCHAR(32);
