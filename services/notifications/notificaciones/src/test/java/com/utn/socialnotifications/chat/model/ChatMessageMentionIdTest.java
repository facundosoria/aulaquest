package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatMessageMentionIdTest {

    @Test
    void identifiesAMentionByMessageAndPerson() {
        final UUID message = UUID.randomUUID();
        final UUID person = UUID.randomUUID();
        final ChatMessageMentionId id = new ChatMessageMentionId(message, person);
        final ChatMessageMentionId empty = new ChatMessageMentionId();

        assertEquals(message, id.getMessageId());
        assertEquals(person, id.getMentionedUserId());
        assertNull(empty.getMessageId());
        assertNull(empty.getMentionedUserId());
        assertEquals(id, id);
        assertEquals(id, new ChatMessageMentionId(message, person));
        assertEquals(id.hashCode(), new ChatMessageMentionId(message, person).hashCode());
        assertNotEquals(id, new ChatMessageMentionId(message, UUID.randomUUID()));
        assertNotEquals(id, new ChatMessageMentionId(UUID.randomUUID(), person));
        assertNotEquals(id, "id");
    }
}
