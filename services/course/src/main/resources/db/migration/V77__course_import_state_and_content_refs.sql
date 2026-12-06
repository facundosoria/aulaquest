-- Course JSON import: identifiers created for each document ref, so a replay or
-- a GET rebuilds the same response, and the subject used by the import.
ALTER TABLE cohort_import ADD COLUMN course_base_id UUID;
ALTER TABLE cohort_import ADD COLUMN section_ids JSONB NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE cohort_import ADD COLUMN material_ids JSONB NOT NULL DEFAULT '{}'::jsonb;

-- Idempotency of GITHUB_REPO materials created by the import through
-- POST /course-cohorts/{id}/contents: one content per (import_id, material_ref).
CREATE TABLE course_content_import_ref (
    import_id UUID NOT NULL REFERENCES cohort_import(import_id) ON DELETE CASCADE,
    material_ref VARCHAR(32) NOT NULL,
    content_id UUID,
    request_hash VARCHAR(64) NOT NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMP NOT NULL,
    PRIMARY KEY (import_id, material_ref)
);
