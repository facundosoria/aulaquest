-- Proportional XP: versioned marker of how challenge_version.xp is interpreted.
-- Historical rows keep NULL, which the engine reads as FLAT. New versions with a
-- configured xp are written as MAX_PROPORTIONAL.
ALTER TABLE challenge_version
    ADD COLUMN xp_semantics VARCHAR(30) NULL;
