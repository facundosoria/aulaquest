-- Additive: a professor can keep reusable custom evaluation profiles (a private library) and select them
-- on any of their challenges. A profile is exactly one of: a preset (no owner), challenge-scoped
-- (owner_challenge_id) or professor-library (owner_professor_id plus a display name). Existing rows are
-- presets or challenge-scoped and are left untouched.
-- The technical name of a library row is a random 'library-<uuid>', so it never collides with presets,
-- challenge-scoped rows or other professors. The display name is unique per professor among the active
-- profiles, ignoring case (PostgreSQL partial unique index); retiring a profile frees its name.
ALTER TABLE evaluation_profiles ADD COLUMN owner_professor_id varchar(255);
ALTER TABLE evaluation_profiles ADD COLUMN library_name varchar(100);
ALTER TABLE evaluation_profiles ADD CONSTRAINT ck_rubric_single_owner CHECK (
    (owner_professor_id IS NULL AND library_name IS NULL)
    OR (owner_professor_id IS NOT NULL AND library_name IS NOT NULL AND owner_challenge_id IS NULL));
CREATE INDEX ix_rubric_professor_library ON evaluation_profiles (owner_professor_id);
CREATE UNIQUE INDEX uq_rubric_library_name ON evaluation_profiles (owner_professor_id, lower(library_name))
    WHERE is_active AND library_name IS NOT NULL;
