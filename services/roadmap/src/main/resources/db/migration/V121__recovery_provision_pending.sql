-- Sections whose recovery could not be decided because Courses did not answer the AI policy. The event that
-- asked for it is not emitted again by any sweep, so without this mark the section stayed without recovery
-- until someone edited a node or called reconcile. A sweep retries only the marked sections (no mass backfill
-- of old ones) and clears the mark once the recovery is decided. Additive: nothing existing is touched.
CREATE TABLE recovery_provision_pending (
    section_id uuid PRIMARY KEY REFERENCES section (id) ON DELETE CASCADE,
    organization_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL DEFAULT now()
);
