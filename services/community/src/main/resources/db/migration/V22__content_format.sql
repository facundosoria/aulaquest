-- V22: content_format, the format in which the body of a post, an answer or a comment is written.
-- Posts and answers are MARKDOWN or HTML (the author chooses); comments are MARKDOWN or TEXT.
-- The body columns keep their names (content_markdown, content_text): the format says how to read them.
-- Every row that exists today is kept as it was shown: posts and answers as MARKDOWN, comments as TEXT,
-- so that a "*" or a "#" typed in an old comment does not change its look.
-- The defaults keep a writer that does not know the column working: they are the values it implied.

ALTER TABLE posts
    ADD COLUMN content_format VARCHAR(16) NOT NULL DEFAULT 'MARKDOWN',
    ADD CONSTRAINT ck_posts_content_format CHECK (content_format IN ('MARKDOWN', 'HTML'));

ALTER TABLE post_answers
    ADD COLUMN content_format VARCHAR(16) NOT NULL DEFAULT 'MARKDOWN',
    ADD CONSTRAINT ck_post_answers_content_format CHECK (content_format IN ('MARKDOWN', 'HTML'));

ALTER TABLE post_comments
    ADD COLUMN content_format VARCHAR(16) NOT NULL DEFAULT 'TEXT',
    ADD CONSTRAINT ck_post_comments_content_format CHECK (content_format IN ('MARKDOWN', 'TEXT'));

-- The format the body had BEFORE the edit, next to previous_content.
ALTER TABLE content_revisions
    ADD COLUMN previous_content_format VARCHAR(16) NOT NULL DEFAULT 'MARKDOWN',
    ADD CONSTRAINT ck_content_revisions_previous_content_format
        CHECK (previous_content_format IN ('MARKDOWN', 'HTML', 'TEXT'));

UPDATE content_revisions SET previous_content_format = 'TEXT' WHERE target_type = 'COMMENT';
