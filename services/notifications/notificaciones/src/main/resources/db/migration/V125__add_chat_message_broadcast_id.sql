-- A message delivered by a teacher broadcast is marked with the campaign that sent it, so the
-- chat can tell it from a message typed in the room. Nullable and without default: messages
-- written before this column existed stay unmarked and no row is rewritten.
ALTER TABLE chat_message
    ADD COLUMN broadcast_id UUID;
