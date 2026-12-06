-- G09-HU47: an active publication can be hidden without withdrawing it.
-- PRIVATE keeps sharing_id, shared_at and the catalog position, so going back
-- to PUBLIC restores the same publication after revalidating version and revision.
ALTER TABLE challenge
    ADD COLUMN catalog_visibility VARCHAR(10);

-- Every publication that already existed was visible when the column was added.
UPDATE challenge
   SET catalog_visibility = 'PUBLIC'
 WHERE sharing_id IS NOT NULL;

-- Visibility belongs to an active publication only, and an active publication
-- always states its visibility: withdrawing clears both columns together.
ALTER TABLE challenge
    ADD CONSTRAINT chk_challenge_catalog_visibility
    CHECK ((sharing_id IS NULL) = (catalog_visibility IS NULL)
       AND (catalog_visibility IS NULL
            OR catalog_visibility IN ('PUBLIC', 'PRIVATE')));
