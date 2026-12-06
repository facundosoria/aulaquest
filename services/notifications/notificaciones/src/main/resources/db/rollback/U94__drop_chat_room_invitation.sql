-- Rollback: U94__drop_chat_room_invitation.sql
-- Description: Undoes V94 (invitations to friend groups).
--
-- Pending invitations are lost with the table; the people who already accepted stay members of
-- their groups, since membership lives in chat_channel_member.

DELETE FROM notification_type_category WHERE notification_type = 'CHAT_GROUP_INVITATION';
DELETE FROM notification_trigger_catalog WHERE trigger_id = 'CHAT_GROUP_INVITATION';
DELETE FROM notification_templates WHERE template_id = 'TPL_CHAT_GROUP_INVITATION';

DROP TABLE IF EXISTS chat_room_invitation;
