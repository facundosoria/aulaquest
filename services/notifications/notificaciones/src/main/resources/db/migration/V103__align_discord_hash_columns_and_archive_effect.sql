-- V96 and V97 declared state_hash as CHAR(64) while the entities map it as varchar(64), so Hibernate schema
-- validation refused to start the service on every database that applied them.
ALTER TABLE course_discord_bot_invite ALTER COLUMN state_hash TYPE VARCHAR(64);
ALTER TABLE user_discord_oauth ALTER COLUMN state_hash TYPE VARCHAR(64);

-- PURGE_SOCIAL was removed from ArchiveEffect together with the course purge, but existing channels still carry
-- it and the entity cannot read them. Social rooms created after ecad3d51 use UNTOUCHED, so the legacy rows move
-- there too: archiving no longer purges them nor keeps them under the academic regime.
-- The DROP takes an ACCESS EXCLUSIVE lock, so no concurrent writer can insert PURGE_SOCIAL between the UPDATE and
-- the new CHECK.
ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_archive_effect;
UPDATE chat_channel SET archive_effect = 'UNTOUCHED' WHERE archive_effect = 'PURGE_SOCIAL';
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_archive_effect
    CHECK (archive_effect IN ('RETAIN_UNDER_REGIME', 'UNTOUCHED'));
