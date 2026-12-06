-- V123 sandbox_dispatch_pins: the publication an attempt was graded against.
--
-- The Sandbox hashes publication_id and publication_revision into the idempotency fingerprint when a request
-- carries them, so a retry must repeat exactly what the first dispatch sent. Additive and nullable: pins of
-- attempts that belong to no publication (every legacy and v1 attempt) keep both columns empty.
ALTER TABLE sandbox_dispatch_pins ADD COLUMN publication_id varchar(36);
ALTER TABLE sandbox_dispatch_pins ADD COLUMN publication_revision varchar(64);
