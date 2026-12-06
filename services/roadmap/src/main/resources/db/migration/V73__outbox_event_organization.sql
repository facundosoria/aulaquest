ALTER TABLE outbox_event ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE outbox_event ADD COLUMN traceparent VARCHAR(128);
ALTER TABLE outbox_event ADD COLUMN request_id VARCHAR(128);
CREATE INDEX ix_outbox_event_organization_status_created
    ON outbox_event (organization_id, status, created_at);
