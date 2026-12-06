-- A review code that reuses the verified ZIP of an earlier code references the stored archive
-- instead of copying its bytea into a second row. The reference is tiny and follows the archive:
-- deleting the source row deletes every reference to it.
CREATE TABLE assessment_review_archive_refs (
    review_id uuid NOT NULL,
    source_review_id uuid NOT NULL,
    CONSTRAINT pk_assessment_review_archive_refs PRIMARY KEY (review_id),
    CONSTRAINT fk_review_archive_ref_source FOREIGN KEY (source_review_id)
        REFERENCES assessment_review_archives (review_id) ON DELETE CASCADE,
    CONSTRAINT fk_review_archive_ref_session FOREIGN KEY (review_id)
        REFERENCES assessment_review_sessions (review_id) ON DELETE CASCADE
);
