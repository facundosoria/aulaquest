-- Publication revision journal for practical challenges. A row records what was frozen
-- with Tema 05 when a draft was published: the Motor definition digest the freeze was
-- requested for and the opaque publication identity and revision Tema 05 answered with.
-- The journal is additive. Challenges published before it exist are marked LEGACY and
-- never receive a fabricated digest, publication identity or revision.
CREATE TABLE challenge_publication_revision (
    id                  UUID         PRIMARY KEY,
    challenge_id        UUID         NOT NULL REFERENCES challenge (id),
    operation_id        UUID         NOT NULL,
    draft_revision      VARCHAR(64),
    status              VARCHAR(20)  NOT NULL,
    publication_id      VARCHAR(255),
    practical_revision  VARCHAR(255),
    created_at          TIMESTAMP    NOT NULL,
    confirmed_at        TIMESTAMP,
    CONSTRAINT uq_challenge_publication_revision_operation UNIQUE (operation_id),
    CONSTRAINT chk_challenge_publication_revision_status
        CHECK (status IN ('FROZEN_PENDING', 'CONFIRMED', 'REJECTED', 'SUPERSEDED', 'LEGACY')),
    CONSTRAINT chk_challenge_publication_revision_digest
        CHECK ((status = 'LEGACY' AND draft_revision IS NULL) OR (status <> 'LEGACY' AND draft_revision IS NOT NULL)),
    CONSTRAINT chk_challenge_publication_revision_confirmed
        CHECK (status <> 'CONFIRMED'
            OR (publication_id IS NOT NULL AND practical_revision IS NOT NULL AND confirmed_at IS NOT NULL)),
    CONSTRAINT chk_challenge_publication_revision_legacy
        CHECK (status <> 'LEGACY'
            OR (publication_id IS NULL AND practical_revision IS NULL AND confirmed_at IS NULL))
);

CREATE INDEX idx_challenge_publication_revision_challenge
    ON challenge_publication_revision (challenge_id, status);

-- One row per already published practical challenge; the challenge id is reused as the
-- row and operation identity so the statement is deterministic and cannot collide.
INSERT INTO challenge_publication_revision (id, challenge_id, operation_id, status, created_at)
SELECT c.id, c.id, c.id, 'LEGACY', CURRENT_TIMESTAMP
FROM challenge c
WHERE c.type = 'PRACTICAL' AND c.status = 'PUBLISHED';
