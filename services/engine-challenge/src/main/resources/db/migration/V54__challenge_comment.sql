-- G09-HU48: flat comments (no replies) that professors, managers and admins leave on
-- the challenges published in the catalog. A comment is soft-deleted so moderation keeps
-- its trace, and it remembers the shared version that was current when it was written.
CREATE TABLE challenge_comment (
    id              UUID         PRIMARY KEY,
    challenge_id    UUID         NOT NULL REFERENCES challenge (id),
    author_id       UUID         NOT NULL,
    shared_version  INTEGER      NOT NULL,
    body            VARCHAR(500) NOT NULL,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP,
    deleted_at      TIMESTAMP
);

-- Newest-first listing of one challenge, the shape every engine listing pages with, and
-- only the live comments matter to that listing.
CREATE INDEX idx_challenge_comment_challenge
    ON challenge_comment (challenge_id, created_at DESC) WHERE deleted_at IS NULL;
