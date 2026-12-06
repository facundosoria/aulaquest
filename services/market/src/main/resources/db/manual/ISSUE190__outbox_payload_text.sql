-- Issue #190: run before deploying the text mapping of outbox_events.payload.
-- ddl-auto=update does not change the type of an existing column, so a database
-- created with the old @Lob mapping keeps payload as oid (large object), which
-- the relay cannot read and the new mapping cannot write.
-- Converts payload to text keeping its content, then unlinks the large objects
-- left orphaned. Idempotent: does nothing if payload is already text.
BEGIN;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_name = 'outbox_events' AND column_name = 'payload' AND data_type = 'oid') THEN
        CREATE TEMP TABLE outbox_payload_oids ON COMMIT DROP AS
            SELECT payload AS lo FROM outbox_events;
        ALTER TABLE outbox_events
            ALTER COLUMN payload TYPE text USING convert_from(lo_get(payload), 'UTF8');
        PERFORM lo_unlink(lo) FROM outbox_payload_oids;
    END IF;
END $$;
COMMIT;
