-- Manual rollback for V7__create_notification_templates.sql.
-- Flyway Community has no "down" migrations: run this by hand, then
-- `DELETE FROM flyway_schema_history WHERE version = '7'` before re-running migrate.
DROP INDEX IF EXISTS ix_notification_templates_event_type;
DROP INDEX IF EXISTS ux_notification_templates_approved_event;
DROP TABLE IF EXISTS notification_templates;
