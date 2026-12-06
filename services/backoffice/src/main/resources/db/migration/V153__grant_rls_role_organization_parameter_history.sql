-- V153: The PARAMETERS_AUDIT export worker runs as backoffice_rls (V20) and since the organization
-- scope it also reads the organization override history created by V151. V45 granted the role only
-- the global history, so the export of an organization ended FAILED with "permission denied".
-- The role gets read-only access to this single table; USAGE on the schema was granted by V45.
-- A custom role (reporting.access.rls-role) needs the same grant applied by hand.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        GRANT USAGE ON SCHEMA administration TO backoffice_rls;
        GRANT SELECT ON administration.organization_parameter_history TO backoffice_rls;
    ELSE
        RAISE WARNING 'Role backoffice_rls does not exist: after creating it, grant USAGE on schema administration and SELECT on administration.organization_parameter_history, or PARAMETERS_AUDIT will fail.';
    END IF;
EXCEPTION WHEN insufficient_privilege THEN
    RAISE WARNING 'Grant for backoffice_rls not applied (%). PARAMETERS_AUDIT export will fail until the grant is applied manually: GRANT USAGE ON SCHEMA administration TO backoffice_rls; GRANT SELECT ON administration.organization_parameter_history TO backoffice_rls;', SQLERRM;
END
$$;
