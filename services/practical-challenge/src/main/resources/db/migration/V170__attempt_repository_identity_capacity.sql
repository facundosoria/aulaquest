-- The provider identity of a student repository is its full name (owner/name),
-- not a bare name: the owner login is up to 39 characters and the repository
-- name up to 100, so the stored proof can reach 140 characters. Widen the
-- cleanup-proof column to a safe capacity; existing rows keep their value.
ALTER TABLE attempts ALTER COLUMN repository_provider_id TYPE varchar(255);
