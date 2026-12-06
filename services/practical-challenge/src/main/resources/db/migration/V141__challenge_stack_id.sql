-- Additive and nullable: the web stack the challenge was created with, from the stack contract. It belongs to
-- the challenge, never to the challenge type row, which is shared by every challenge of its (type, language,
-- frontend) pair. A row that predates the column, or one created without a stack, keeps NULL and is provisioned
-- from the base template it had before the stack existed.
ALTER TABLE practical_challenges
    ADD COLUMN IF NOT EXISTS stack_id varchar(64);
