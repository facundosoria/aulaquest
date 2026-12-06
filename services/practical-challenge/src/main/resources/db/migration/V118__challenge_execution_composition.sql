-- Additive and nullable: a row that predates the column keeps its meaning (legacy composition, no explicit function).
ALTER TABLE practical_challenges
    ADD COLUMN IF NOT EXISTS composition_version integer;
ALTER TABLE practical_challenges
    ADD COLUMN IF NOT EXISTS execution_function varchar(16);
