-- V178 the template ledger records the one-off composition migration as its own origin.
--
-- UnpublishedCompositionMigrationService rewrites the tests branch of an unpublished challenge through the shared
-- template CAS, so the operation is journaled like web authoring and the teacher Git proxy. V83 declared the origin
-- column with a check of its three then-existing values; the migration adds no column and no row, it only admits the
-- fourth origin. Published challenges are never migrated, so no existing row changes.
ALTER TABLE challenge_template_version DROP CONSTRAINT ck_template_version_source;
ALTER TABLE challenge_template_version ADD CONSTRAINT ck_template_version_source
    CHECK (source IN ('BASELINE', 'WEB', 'GIT', 'MIGRATION'));
