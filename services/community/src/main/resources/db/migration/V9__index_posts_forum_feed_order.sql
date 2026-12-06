-- V9: index the per-forum feed order (issue 114).
-- With a forum selected the feed orders by is_featured DESC first, then by created_at DESC, id
-- (tab "recent") or by score DESC, created_at DESC, id (tab "popular"). No index covered either
-- order, so every page read all the rows of the forum and sorted them. Each index below matches
-- one of those ORDER BY clauses exactly, so a page is a short walk of the index (LIMIT/OFFSET).
-- Soft-deleted posts never reach a listing, hence the partial predicate. Hidden posts depend on
-- the viewer and stay a row filter. CREATE INDEX runs inside the Flyway transaction (no
-- CONCURRENTLY), as in V8; build it in a maintenance window if posts ever grows large.

CREATE INDEX IF NOT EXISTS idx_posts_forum_recent
    ON posts (cohort_id, forum_id, is_featured DESC, created_at DESC, id)
    WHERE NOT is_deleted;

CREATE INDEX IF NOT EXISTS idx_posts_forum_popular
    ON posts (cohort_id, forum_id, is_featured DESC, score DESC, created_at DESC, id)
    WHERE NOT is_deleted;
