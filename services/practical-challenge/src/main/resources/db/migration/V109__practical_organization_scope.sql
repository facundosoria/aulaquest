-- Every tenant row is born with its organization. New resources receive it from trusted
-- identity or from their persisted parent; there is no default, no backfill and no
-- fallback organization, so an insert without one fails.
ALTER TABLE practical_challenges ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE attempts ADD COLUMN organization_id UUID NOT NULL;

CREATE INDEX idx_practical_challenges_org_created
    ON practical_challenges (organization_id, creation_datetime DESC);

CREATE INDEX idx_attempts_org_created
    ON attempts (organization_id, creation_datetime DESC);

-- Only platform catalogue events are global; every other event belongs to an organization.
ALTER TABLE platform_event_outbox
    ADD COLUMN aggregate_type varchar(16) NOT NULL,
    ADD COLUMN organization_id UUID,
    ADD CONSTRAINT ck_platform_event_outbox_org_unless_catalog
        CHECK (aggregate_type = 'CATALOG' OR organization_id IS NOT NULL);

CREATE INDEX idx_platform_event_outbox_org_pending
    ON platform_event_outbox (organization_id, aggregate_type, message_key, id)
    WHERE published_at IS NULL;

ALTER TABLE llm_event_outbox ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX idx_llm_event_outbox_org_status
    ON llm_event_outbox (organization_id, status, next_attempt_at, created_at);

ALTER TABLE motor_ai_outbox ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX idx_motor_ai_outbox_org_status
    ON motor_ai_outbox (organization_id, status, next_attempt_at, created_at);

ALTER TABLE git_evidence_outbox ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX idx_git_evidence_outbox_org_pending
    ON git_evidence_outbox (organization_id, accepted_at, evidence_id)
    WHERE delivery_state = 'PENDING';
