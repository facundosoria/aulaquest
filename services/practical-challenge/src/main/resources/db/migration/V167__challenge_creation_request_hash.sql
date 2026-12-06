-- Additive and nullable: the SHA-256 fingerprint of the creation request that inserted the challenge. A replay of
-- POST /challenges with the same challenge_id is answered with the stored row only when its body has the same
-- fingerprint; a different body is refused with 409. Rows that predate the column, and rows created from a Motor
-- hand-off without challenge data, keep NULL and are answered as before.
ALTER TABLE practical_challenges
    ADD COLUMN IF NOT EXISTS creation_request_hash varchar(64);
