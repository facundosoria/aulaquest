-- Remove legacy TUP defaults from organization-scoped tables.
ALTER TABLE cohort_communities ALTER COLUMN organization_id DROP DEFAULT;
ALTER TABLE challenge_closures ALTER COLUMN organization_id DROP DEFAULT;
ALTER TABLE outbox_events ALTER COLUMN organization_id DROP DEFAULT;
ALTER TABLE processed_events ALTER COLUMN organization_id DROP DEFAULT;
