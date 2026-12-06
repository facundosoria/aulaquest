-- G09 v1.1.0: flat XP reward in challenge settings (supersedes xp_multiplier).
ALTER TABLE challenge_version
    ADD COLUMN xp INTEGER NULL;
