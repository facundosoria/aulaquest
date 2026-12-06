-- Attachments in answers and comments (Issue #214)
ALTER TABLE post_attachments
    ADD COLUMN answer_id UUID NULL REFERENCES post_answers(id) ON DELETE CASCADE,
    ADD COLUMN comment_id UUID NULL REFERENCES post_comments(id) ON DELETE CASCADE;

CREATE INDEX idx_attachments_answer ON post_attachments(answer_id);
CREATE INDEX idx_attachments_comment ON post_attachments(comment_id);
