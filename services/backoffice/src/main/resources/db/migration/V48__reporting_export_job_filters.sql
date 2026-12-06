-- V48: filters of a PARAMETERS_AUDIT export (#11866).
-- The audit export reads the same rows GET /audit does, with the same filters:
-- resource, actor_id, event_type, from and to, stored with their wire names.
-- NULL for every other export type and for an audit export of the whole history.

ALTER TABLE reporting.export_job
    ADD COLUMN filters JSONB NULL;

COMMENT ON COLUMN reporting.export_job.filters IS
    'Filters of a PARAMETERS_AUDIT export (resource, actor_id, event_type, from, to); NULL otherwise';

-- The event type filter tells a definition creation from a change the way GET /audit does:
-- version 1 of a definition that no migration seeded. The export worker runs as backoffice_rls
-- (V20, V45), so that role also needs to read administration.parameter_definition. Same pattern
-- and same caveat as V45: a custom role (REPORTING_RLS_ROLE) needs the grant applied by hand.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        GRANT SELECT ON administration.parameter_definition TO backoffice_rls;
    ELSE
        RAISE WARNING 'Role backoffice_rls does not exist: after creating it, grant SELECT on administration.parameter_definition, or a PARAMETERS_AUDIT export filtered by event type will fail.';
    END IF;
EXCEPTION WHEN insufficient_privilege THEN
    RAISE WARNING 'Grant for backoffice_rls not applied (%). A PARAMETERS_AUDIT export filtered by event type will fail until it is applied manually: GRANT SELECT ON administration.parameter_definition TO backoffice_rls;', SQLERRM;
END
$$;
