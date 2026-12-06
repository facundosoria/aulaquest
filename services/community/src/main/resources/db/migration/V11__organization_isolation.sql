-- Each service keeps its own Flyway sequence. V1 remains immutable in this adoption branch.
ALTER TABLE cohort_communities ADD COLUMN organization_id UUID;
UPDATE cohort_communities
SET organization_id = '00000000-0000-4000-8000-000000000001'
WHERE organization_id IS NULL;
ALTER TABLE cohort_communities ALTER COLUMN organization_id SET NOT NULL;
CREATE INDEX idx_cohort_communities_organization ON cohort_communities(organization_id, cohort_id);

ALTER TABLE challenge_closures ADD COLUMN organization_id UUID;
UPDATE challenge_closures
SET organization_id = '00000000-0000-4000-8000-000000000001'
WHERE organization_id IS NULL;
ALTER TABLE challenge_closures ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE challenge_closures DROP CONSTRAINT challenge_closures_pkey;
ALTER TABLE challenge_closures ADD CONSTRAINT pk_challenge_closures
    PRIMARY KEY (organization_id, user_id, challenge_id, cohort_id);
CREATE INDEX idx_challenge_closures_organization ON challenge_closures(organization_id, cohort_id);

ALTER TABLE outbox_events ADD COLUMN organization_id UUID;
UPDATE outbox_events
SET organization_id = '00000000-0000-4000-8000-000000000001'
WHERE organization_id IS NULL;
ALTER TABLE outbox_events ALTER COLUMN organization_id SET NOT NULL;
CREATE INDEX idx_outbox_organization_created ON outbox_events(organization_id, created_at);
ALTER TABLE outbox_events ADD COLUMN traceparent VARCHAR(100);
ALTER TABLE outbox_events ADD COLUMN request_id VARCHAR(128);

ALTER TABLE processed_events ADD COLUMN organization_id UUID;
ALTER TABLE processed_events ADD COLUMN consumer_id VARCHAR(100);
UPDATE processed_events
SET organization_id = '00000000-0000-4000-8000-000000000001',
    consumer_id = topic
WHERE organization_id IS NULL OR consumer_id IS NULL;
ALTER TABLE processed_events ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE processed_events ALTER COLUMN consumer_id SET NOT NULL;
ALTER TABLE processed_events DROP CONSTRAINT processed_events_pkey;
ALTER TABLE processed_events ADD CONSTRAINT pk_processed_events
    PRIMARY KEY (organization_id, consumer_id, event_id);
CREATE INDEX idx_processed_events_topic ON processed_events(topic, processed_at);
