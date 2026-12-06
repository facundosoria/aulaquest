-- A challenge created with auto_publish = false stays a draft until its author publishes it by hand: neither the
-- content-confirmed event nor the opening sweep publishes it (course JSON import, issue #490).
-- Existing challenges keep the automatic publication they had.
ALTER TABLE challenge ADD COLUMN auto_publish BOOLEAN NOT NULL DEFAULT TRUE;
