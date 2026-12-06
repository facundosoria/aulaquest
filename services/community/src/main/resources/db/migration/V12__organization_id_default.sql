-- Gradual rollout: rows written by instances that do not know organization_id yet fall into the TUP organization.
ALTER TABLE cohort_communities ALTER COLUMN organization_id SET DEFAULT '00000000-0000-4000-8000-000000000001';
ALTER TABLE challenge_closures ALTER COLUMN organization_id SET DEFAULT '00000000-0000-4000-8000-000000000001';
ALTER TABLE outbox_events ALTER COLUMN organization_id SET DEFAULT '00000000-0000-4000-8000-000000000001';
ALTER TABLE processed_events ALTER COLUMN organization_id SET DEFAULT '00000000-0000-4000-8000-000000000001';
