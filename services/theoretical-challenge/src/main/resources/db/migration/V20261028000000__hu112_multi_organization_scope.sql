-- V20261028000000: HU112 - every root row belongs to one organization.
--
-- New platform volumes are empty when this migration runs. Each scoped root receives a required organization_id
-- with no DEFAULT, so every writer must provide the owner explicitly. Child tables inherit the organization through
-- their parent foreign keys and do not duplicate the column (item_versions, item_audit, item_category_links,
-- content_items, draft_attempt, calculated_item_draw, evaluation, evaluation_item, manual_correction,
-- correction_history, content_copies, recalculation, evaluation_revision, grade_rectification, grade_appeal).
--
-- Global unique indexes stay global on purpose: author ids are Users account ids (one account per organization,
-- UUIDs unique across the platform) and challenge/delivery ids are engine UUIDs, so they never collide between
-- organizations (ux_items_author_origin, ux_items_author_course_marketplace_source, ux_item_categories_author_name,
-- challenge_owner PK, draft_attempt/evaluation delivery_id).
--
-- Grants: V2 left default privileges for the app user, so sharing_scopes gets SELECT/INSERT/UPDATE and, since HU20,
-- no DELETE.

-- Every root table is empty in a database created from the earlier migrations.
ALTER TABLE teoricos.items ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.item_categories ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.contents ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.challenge_owner ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.anonymization_run ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.outbox_event ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.processed_event ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE teoricos.course_cohort_state ADD COLUMN organization_id UUID NOT NULL;

-- Idempotency of consumed events is per organization: the same event_id seen in two organizations is
-- two independent facts.
ALTER TABLE teoricos.processed_event DROP CONSTRAINT IF EXISTS processed_event_pkey;
ALTER TABLE teoricos.processed_event
    ADD CONSTRAINT pk_processed_event PRIMARY KEY (organization_id, event_id);

-- An archived cohort is keyed by its organization too: a wrong archive projected for one organization (say, an
-- event that asserted it before any local row used the cohort) must not stop the real one of another organization.
ALTER TABLE teoricos.course_cohort_state DROP CONSTRAINT IF EXISTS course_cohort_state_pkey;
ALTER TABLE teoricos.course_cohort_state
    ADD CONSTRAINT pk_course_cohort_state PRIMARY KEY (course_cohort_id, organization_id);

-- Listings filter by organization in the predicate before paging and counting.
CREATE INDEX IF NOT EXISTS idx_items_organization_author
    ON teoricos.items (organization_id, author_id)
    WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_contents_organization_author
    ON teoricos.contents (organization_id, author_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_contents_organization_challenge
    ON teoricos.contents (organization_id, challenge_id);
CREATE INDEX IF NOT EXISTS idx_item_categories_organization_author
    ON teoricos.item_categories (organization_id, author_id)
    WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_anonymization_run_organization_executed_at
    ON teoricos.anonymization_run (organization_id, executed_at DESC, id DESC)
    WHERE deleted_at IS NULL;

-- Explicit cross-organization publication of a question. ORGANIZATION keeps it inside the author's
-- organization; PLATFORM offers it to every organization. A reference table instead of a CHECK, so a new
-- scope is one INSERT (CONTRIBUTING section 8).
CREATE TABLE IF NOT EXISTS teoricos.sharing_scopes (
    code VARCHAR(16) PRIMARY KEY
);

INSERT INTO teoricos.sharing_scopes (code) VALUES
    ('ORGANIZATION'),
    ('PLATFORM')
ON CONFLICT (code) DO NOTHING;

ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS sharing_scope VARCHAR(16);
UPDATE teoricos.items SET sharing_scope = 'ORGANIZATION' WHERE sharing_id IS NOT NULL AND sharing_scope IS NULL;
ALTER TABLE teoricos.items
    ADD CONSTRAINT fk_items_sharing_scope FOREIGN KEY (sharing_scope) REFERENCES teoricos.sharing_scopes (code);
-- A scope exists exactly while the question is shared; ck_items_sharing_complete is not rewritten.
ALTER TABLE teoricos.items ADD CONSTRAINT ck_items_sharing_scope_complete
    CHECK ((sharing_id IS NULL) = (sharing_scope IS NULL));

DROP INDEX IF EXISTS teoricos.idx_items_active_sharing;
CREATE INDEX IF NOT EXISTS idx_items_active_sharing_by_organization
    ON teoricos.items (organization_id, shared_at DESC, id DESC)
    WHERE sharing_id IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_items_active_platform_sharing
    ON teoricos.items (shared_at DESC, id DESC)
    WHERE sharing_scope = 'PLATFORM' AND deleted_at IS NULL;
