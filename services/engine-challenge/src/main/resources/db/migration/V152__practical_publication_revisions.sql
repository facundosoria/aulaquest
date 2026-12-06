-- A published practical challenge can be frozen again when its Tema 05 content changes (tests, rubric, starter),
-- even if Motor's own definition did not: each confirmed revision is identified by the draft digest and the
-- Practical revision together, and the pin moves to the newest one. A draft keeps one live row per digest as
-- before; an in-flight freeze stays unique per digest so concurrent operations still join it. Additive: no row
-- changes, only the uniqueness of confirmed rows is widened to include the Practical revision.
DROP INDEX uq_challenge_publication_revision_live_digest;

CREATE UNIQUE INDEX uq_challenge_publication_revision_live_digest
    ON challenge_publication_revision (challenge_id, draft_revision)
    WHERE status IN ('FROZEN_PENDING', 'LEGACY_DRAFT');

CREATE UNIQUE INDEX uq_challenge_publication_revision_confirmed
    ON challenge_publication_revision (challenge_id, draft_revision, practical_revision)
    WHERE status = 'CONFIRMED';
