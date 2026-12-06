-- One person's decision to stop being notified about one channel (HU3/17, T01).
--
-- It is NOT a column on chat_channel_member on purpose. That table keeps membership *history*:
-- leaving only sets left_at, and coming back inserts a second row (see the partial unique index
-- uk_chat_channel_member_active in V20). A mute stored there would be silently lost every time the
-- course projection closes and recreates a membership. It also has a different writer: memberships
-- follow the Kafka course roster, while this row is only ever written by the person it belongs to.
CREATE TABLE chat_channel_mute (
    user_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    muted BOOLEAN NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- user_id leads the key so that "every channel this person muted", the query the chat list runs
    -- on every render, is a prefix scan of the primary key. The exact pair lookup uses it too, so
    -- no second index is needed.
    CONSTRAINT pk_chat_channel_mute PRIMARY KEY (user_id, channel_id),
    -- A preference about a channel that no longer exists is meaningless, so it follows the channel.
    CONSTRAINT fk_chat_channel_mute_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE
);
