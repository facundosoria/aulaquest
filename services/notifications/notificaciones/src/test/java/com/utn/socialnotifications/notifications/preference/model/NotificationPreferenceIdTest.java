package com.utn.socialnotifications.notifications.preference.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationPreferenceIdTest {

    @Test
    void identifiesAPreferenceByUserAndCategory() {
        final UUID user = UUID.randomUUID();
        final NotificationPreferenceId id = new NotificationPreferenceId(user, "CHAT");

        assertEquals(user, id.getUserId());
        assertEquals("CHAT", id.getCategory());
        assertEquals(id, id);
        assertEquals(id, new NotificationPreferenceId(user, "CHAT"));
        assertEquals(id.hashCode(), new NotificationPreferenceId(user, "CHAT").hashCode());
        assertNotEquals(id, new NotificationPreferenceId(user, "ALERTS"));
        assertNotEquals(id, new NotificationPreferenceId(UUID.randomUUID(), "CHAT"));
        assertNotEquals(id, "id");
    }

    @Test
    void jpaFillsAnEmptyId() {
        final UUID user = UUID.randomUUID();
        final NotificationPreferenceId id = new NotificationPreferenceId();
        assertNull(id.getUserId());
        assertNull(id.getCategory());

        id.setUserId(user);
        id.setCategory("CHAT");

        assertEquals(new NotificationPreferenceId(user, "CHAT"), id);
    }
}
