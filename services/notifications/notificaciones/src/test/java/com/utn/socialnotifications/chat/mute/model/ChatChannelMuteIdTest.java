package com.utn.socialnotifications.chat.mute.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatChannelMuteIdTest {

    @Test
    void identifiesAMuteByUserAndChannel() {
        final UUID user = UUID.randomUUID();
        final UUID channel = UUID.randomUUID();
        final ChatChannelMuteId id = new ChatChannelMuteId(user, channel);
        final ChatChannelMuteId empty = new ChatChannelMuteId();

        assertEquals(user, id.getUserId());
        assertEquals(channel, id.getChannelId());
        assertNull(empty.getUserId());
        assertNull(empty.getChannelId());
        assertEquals(id, id);
        assertEquals(id, new ChatChannelMuteId(user, channel));
        assertEquals(id.hashCode(), new ChatChannelMuteId(user, channel).hashCode());
        assertNotEquals(id, new ChatChannelMuteId(user, UUID.randomUUID()));
        assertNotEquals(id, new ChatChannelMuteId(UUID.randomUUID(), channel));
        assertNotEquals(id, "id");
    }
}
