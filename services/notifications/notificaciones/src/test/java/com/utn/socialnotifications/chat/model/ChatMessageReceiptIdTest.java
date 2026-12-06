package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatMessageReceiptIdTest {

    @Test
    void constructors_getters_and_equality_work() {
        UUID messageId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        ChatMessageReceiptId id = new ChatMessageReceiptId(messageId, userId);
        ChatMessageReceiptId same = new ChatMessageReceiptId(messageId, userId);
        ChatMessageReceiptId empty = new ChatMessageReceiptId();

        assertEquals(messageId, id.getMessageId());
        assertEquals(userId, id.getUserId());
        assertNull(empty.getMessageId());
        assertNull(empty.getUserId());
        assertEquals(id, id);
        assertEquals(id, same);
        assertEquals(id.hashCode(), same.hashCode());
        assertNotEquals(id, new ChatMessageReceiptId(messageId, UUID.randomUUID()));
        assertNotEquals(id, "id");
    }
}
