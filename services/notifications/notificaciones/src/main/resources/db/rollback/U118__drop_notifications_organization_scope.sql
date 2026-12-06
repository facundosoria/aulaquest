-- Rollback: U118__drop_notifications_organization_scope.sql
-- Description: Removes the organization scope V118 added to notifications and user_notifications. Run after U119.

DROP INDEX IF EXISTS idx_user_notifications_org_user_unread;
DROP INDEX IF EXISTS idx_notifications_org_recipient_unread;
ALTER TABLE user_notifications DROP COLUMN IF EXISTS organization_id;
ALTER TABLE notifications DROP COLUMN IF EXISTS organization_id;
