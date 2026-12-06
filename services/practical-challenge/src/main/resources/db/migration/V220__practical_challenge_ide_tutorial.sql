-- Marks the challenge as the IDE tutorial: the desktop opens its wizard mode. Existing rows stay FALSE.
-- It is only an interface signal: the cut of the rewards lives in the engine (engine-challenge).
ALTER TABLE practical_challenges
    ADD COLUMN ide_tutorial BOOLEAN NOT NULL DEFAULT FALSE;
