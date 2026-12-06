ALTER TABLE course_ranking_settings
    ADD COLUMN compact_hidden_fields VARCHAR(255) NOT NULL DEFAULT '';

ALTER TABLE course_ranking_settings
    ADD COLUMN full_hidden_fields VARCHAR(255) NOT NULL DEFAULT '';
