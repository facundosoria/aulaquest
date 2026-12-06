-- V5: content_revisions, the version history of posts, answers and comments.
-- One row is written per edit that changes the title or the body, and it holds the state the
-- content had BEFORE that edit, so the current text stays in its own table and the history
-- lists every earlier one. Edits by third parties are also in moderation_audit_logs; this table
-- covers every edit, including the author's own. Rows are only ever inserted.

CREATE TABLE content_revisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    target_type VARCHAR(20) NOT NULL,
    target_id UUID NOT NULL,
    previous_title VARCHAR(255) NULL,          -- only posts have a title
    previous_content TEXT NOT NULL,
    editor_user_id UUID NOT NULL,
    edited_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_content_revisions_target_type CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT'))
);

CREATE INDEX idx_content_revisions_target ON content_revisions(target_type, target_id, edited_at DESC);
