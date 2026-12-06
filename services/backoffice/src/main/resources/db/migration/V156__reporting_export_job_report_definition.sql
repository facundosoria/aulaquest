-- V156: definition of a DYNAMIC_METRICS export.
-- The export runs the dynamic report engine (POST /reports/run) with the definition its request carried:
-- course_id, metrics, group_by, risk_levels, from and to, stored with their wire names and with the
-- period already resolved (from and to are always present), so a job that runs later reads the same days.
-- NULL for every other export type. The worker reads export_job as the application user, so this column
-- needs no new grant.

ALTER TABLE reporting.export_job
    ADD COLUMN report_definition JSONB NULL;

COMMENT ON COLUMN reporting.export_job.report_definition IS
    'Definition of a DYNAMIC_METRICS export (course_id, metrics, group_by, risk_levels, from, to); NULL otherwise';
