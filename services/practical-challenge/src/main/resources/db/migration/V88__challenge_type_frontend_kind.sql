ALTER TABLE challenge_types
    ADD COLUMN IF NOT EXISTS frontend_kind varchar(30) NOT NULL DEFAULT 'NONE';
