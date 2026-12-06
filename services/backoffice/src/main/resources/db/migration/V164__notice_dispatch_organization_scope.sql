-- V164: scope manual notices by organization. V38 made the idempotency key unique for the whole
-- system, so a key reused in another organization replayed the first organization's notice and
-- every notice left for Kafka without organization. As in V150 and V154 the column has no default
-- and no backfill: a write without organization fails instead of landing in another tenant, and
-- databases that already hold notices must be recreated.

ALTER TABLE reporting.notice_dispatch
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE reporting.notice_dispatch
    DROP CONSTRAINT uq_notice_dispatch_idempotency;
ALTER TABLE reporting.notice_dispatch
    ADD CONSTRAINT uq_notice_dispatch_organization_idempotency UNIQUE (organization_id, idempotency_key);

CREATE INDEX idx_notice_dispatch_organization_created
    ON reporting.notice_dispatch (organization_id, created_at DESC);
