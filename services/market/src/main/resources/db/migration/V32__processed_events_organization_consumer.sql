-- Idempotent consumption is scoped by the required event organization and consumer. Volumes start
-- empty, so both columns are born NOT NULL with no default and no data updates.
ALTER TABLE processed_events ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE processed_events ADD COLUMN consumer VARCHAR(60) NOT NULL;

ALTER TABLE processed_events DROP CONSTRAINT IF EXISTS processed_events_pkey;
ALTER TABLE processed_events ADD CONSTRAINT pk_processed_events
    PRIMARY KEY (organization_id, consumer, event_id);
