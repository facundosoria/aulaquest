-- Role the author held in the cohort when the post was published (issue 257).
-- It lets the feed filter by author scope without resolving every author's role on each request.
-- Rows that already exist stay NULL: the role they held at publication time cannot be rebuilt.
ALTER TABLE posts ADD COLUMN author_role VARCHAR(30);

ALTER TABLE posts ADD CONSTRAINT chk_posts_author_role
    CHECK (author_role IS NULL OR author_role IN
        ('ADMIN', 'GESTOR', 'PROFESSOR', 'PROFESSOR_READ_ONLY', 'STUDENT_MODERATOR', 'STUDENT', 'NONE'));
