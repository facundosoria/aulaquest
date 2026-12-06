-- Optional text the teacher writes about a content (what it is, what to read first).
-- Null when there is none; every existing row keeps working without it.
ALTER TABLE course_content
    ADD COLUMN description VARCHAR(2000);
