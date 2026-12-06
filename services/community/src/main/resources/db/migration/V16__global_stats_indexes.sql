-- V16: indexes for global and cohort activity statistics queries (issue 215).
-- V1 to V15 are frozen.
-- Partial indexes covering visible content (excluding deleted and hidden rows)
-- to optimize the aggregate calculations of posts, answers, comments and active cohorts.

CREATE INDEX IF NOT EXISTS idx_posts_cohort_visible
    ON posts (cohort_id, created_at)
    WHERE NOT is_deleted AND status <> 'HIDDEN';

CREATE INDEX IF NOT EXISTS idx_answers_visible
    ON post_answers (post_id, created_at)
    WHERE NOT is_deleted AND NOT is_hidden;

CREATE INDEX IF NOT EXISTS idx_comments_cohort_created
    ON post_comments (cohort_id, created_at)
    WHERE NOT is_deleted AND NOT is_hidden;
