-- Distinguishes a confirmation recorded without life data by a release that already understands it
-- (outcome still to be confirmed) from a historical one recorded before V109 (outcome unverifiable).
-- Existing rows stay false: they are the ones that are read as historical.
ALTER TABLE attempt_liquidation_confirmation
    ADD COLUMN recorded_with_life_contract BOOLEAN NOT NULL DEFAULT FALSE;
