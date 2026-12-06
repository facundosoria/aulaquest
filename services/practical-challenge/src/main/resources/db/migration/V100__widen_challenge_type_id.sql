-- Composed challenge type ids (<language>-<slug>-<frontend>-v1) exceed 36 characters,
-- e.g. java-architecture-modeling-angular-v1 (38). Widen the key and its only FK column.
ALTER TABLE challenge_types ALTER COLUMN challenge_type_id TYPE varchar(64);
ALTER TABLE practical_challenges ALTER COLUMN challenge_type_id TYPE varchar(64);
