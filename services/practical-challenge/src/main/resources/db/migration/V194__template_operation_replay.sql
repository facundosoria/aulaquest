-- V194 idempotent replay of a template save.
--
-- A repeated operation_id whose write finished must return the stored result instead of failing as busy, and a
-- different payload under the same operation_id must be refused. The digest of the request and the commit the
-- save answered with are recorded when the version finalizes (the same update that seals the row), so the
-- finalized-row immutability trigger of V83 is untouched. Additive and nullable: rows written before this
-- migration replay from their stored refs. They have a null payload_hash, so for those legacy rows only, a reused
-- operation_id with different content replays the old result instead of being refused as a mismatch. A new row
-- whose first attempt answered an error keeps payload_hash with a null result_commit_sha and is refused on replay.

ALTER TABLE challenge_template_version
    ADD COLUMN payload_hash varchar(64),
    ADD COLUMN result_commit_sha varchar(64),
    ADD COLUMN result_committed_at timestamptz;
