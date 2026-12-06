-- Additive: which style criteria a rubric evaluates. Existing rubrics keep the
-- three original ones, so their results do not change; corrections already issued are not recomputed.
ALTER TABLE evaluation_profiles
    ADD COLUMN style_checks varchar(255) NOT NULL DEFAULT 'NAMING,LONG_METHOD,DUPLICATE_LITERAL';
