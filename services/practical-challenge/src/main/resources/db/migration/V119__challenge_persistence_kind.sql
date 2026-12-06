-- Additive and nullable: every row that predates the column has no application persistence.
ALTER TABLE practical_challenges
    ADD COLUMN IF NOT EXISTS persistence_kind varchar(16);
