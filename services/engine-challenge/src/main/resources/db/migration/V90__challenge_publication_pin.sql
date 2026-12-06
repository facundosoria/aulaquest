-- Pins the one journal row a practical publication relied on and keeps one live row per draft digest.
-- LEGACY_DRAFT: Tema 05 declared the draft a v1/legacy challenge (no composition) and stored nothing,
-- so the draft publishes through the legacy content check, bound to the digest it was asked for.
-- published_at: set once, inside the publishing transaction, on the CONFIRMED or LEGACY_DRAFT row the
-- draft was published with; attempts rely on that row only, never on an arbitrary or stale one.
-- Additive: no CONFIRMED row has been written outside the disabled flag, and LEGACY rows are pinned
-- at their creation time because they are the publication of a challenge published before V87.
ALTER TABLE challenge_publication_revision DROP CONSTRAINT chk_challenge_publication_revision_status;
ALTER TABLE challenge_publication_revision
    ADD CONSTRAINT chk_challenge_publication_revision_status
        CHECK (status IN ('FROZEN_PENDING', 'CONFIRMED', 'REJECTED', 'SUPERSEDED', 'LEGACY', 'LEGACY_DRAFT'));

ALTER TABLE challenge_publication_revision
    ADD CONSTRAINT chk_challenge_publication_revision_legacy_draft
        CHECK (status <> 'LEGACY_DRAFT'
            OR (publication_id IS NULL AND practical_revision IS NULL AND confirmed_at IS NULL));

ALTER TABLE challenge_publication_revision ADD COLUMN published_at TIMESTAMP;

ALTER TABLE challenge_publication_revision
    ADD CONSTRAINT chk_challenge_publication_revision_published
        CHECK (published_at IS NULL OR status IN ('CONFIRMED', 'LEGACY', 'LEGACY_DRAFT'));

UPDATE challenge_publication_revision SET published_at = created_at WHERE status = 'LEGACY';

-- At most one pinned publication per challenge.
CREATE UNIQUE INDEX uq_challenge_publication_revision_published
    ON challenge_publication_revision (challenge_id) WHERE published_at IS NOT NULL;

-- At most one live row per draft digest: concurrent operations join it instead of confirming twice.
CREATE UNIQUE INDEX uq_challenge_publication_revision_live_digest
    ON challenge_publication_revision (challenge_id, draft_revision)
    WHERE status IN ('FROZEN_PENDING', 'CONFIRMED', 'LEGACY_DRAFT');
