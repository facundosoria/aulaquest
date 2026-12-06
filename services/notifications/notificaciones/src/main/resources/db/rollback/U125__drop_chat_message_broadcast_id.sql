-- Rollback: U125__drop_chat_message_broadcast_id.sql
-- Description: Removes the broadcast_id column V125 added. Never applied automatically.
ALTER TABLE chat_message
    DROP COLUMN broadcast_id;
