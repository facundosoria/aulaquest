-- Rollback: U55__drop_community_notification_triggers.sql
-- Description: Removes the community (G08) templates, triggers and bell category seeded by V55.

DELETE FROM notification_type_category WHERE notification_type IN ('COMMUNITY_ANSWER_RECEIVED', 'COMMUNITY_COMMENT_RECEIVED', 'COMMUNITY_ANSWER_ACCEPTED', 'COMMUNITY_CONTENT_MODERATED');

DELETE FROM notification_category WHERE code = 'COMMUNITY';

DELETE FROM notification_trigger_catalog WHERE trigger_id IN ('COMMUNITY_ANSWER_RECEIVED', 'COMMUNITY_COMMENT_RECEIVED', 'COMMUNITY_ANSWER_ACCEPTED', 'COMMUNITY_CONTENT_MODERATED');

DELETE FROM notification_templates WHERE event_type IN ('COMMUNITY_ANSWER_RECEIVED', 'COMMUNITY_COMMENT_RECEIVED', 'COMMUNITY_ANSWER_ACCEPTED', 'COMMUNITY_CONTENT_MODERATED');
