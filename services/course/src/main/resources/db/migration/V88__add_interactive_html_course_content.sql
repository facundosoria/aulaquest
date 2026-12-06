-- Interactive activities are distinct from FILE HTML, which remains sanitized and inert.
ALTER TABLE course_content DROP CONSTRAINT course_content_content_kind_check;
ALTER TABLE course_content ADD CONSTRAINT course_content_content_kind_check
    CHECK (content_kind IN ('FILE', 'HTML_INTERACTIVE', 'LINK', 'VIDEO_EXTERNAL', 'GITHUB_REPO'));

ALTER TABLE course_content DROP CONSTRAINT ck_course_content_shape;
ALTER TABLE course_content ADD CONSTRAINT ck_course_content_shape CHECK (
    (content_kind IN ('FILE', 'HTML_INTERACTIVE')
        AND object_key IS NOT NULL AND original_name IS NOT NULL
        AND content_type IS NOT NULL AND size_bytes IS NOT NULL
        AND external_url IS NULL)
    OR
    (content_kind NOT IN ('FILE', 'HTML_INTERACTIVE')
        AND external_url IS NOT NULL AND object_key IS NULL
        AND original_name IS NULL AND content_type IS NULL AND size_bytes IS NULL)
);

ALTER TABLE course_content ADD CONSTRAINT ck_course_content_interactive_html CHECK (
    content_kind <> 'HTML_INTERACTIVE'
    OR (content_type = 'text/html'
        AND (lower(original_name) LIKE '%.html' OR lower(original_name) LIKE '%.htm'))
);
