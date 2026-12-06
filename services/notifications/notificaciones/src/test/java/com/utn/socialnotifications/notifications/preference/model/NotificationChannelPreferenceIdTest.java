package com.utn.socialnotifications.notifications.preference.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationChannelPreferenceIdTest {

    @Test
    void identifiesAChannelPreferenceByUserCategoryAndChannel() {
        final UUID user = UUID.randomUUID();
        final NotificationChannelPreferenceId id = new NotificationChannelPreferenceId(user, "CHAT", "EMAIL");

        assertEquals(id, id);
        assertEquals(id, new NotificationChannelPreferenceId(user, "CHAT", "EMAIL"));
        assertEquals(id.hashCode(), new NotificationChannelPreferenceId(user, "CHAT", "EMAIL").hashCode());
        assertNotEquals(id, new NotificationChannelPreferenceId(UUID.randomUUID(), "CHAT", "EMAIL"));
        assertNotEquals(id, new NotificationChannelPreferenceId(user, "ALERTS", "EMAIL"));
        assertNotEquals(id, new NotificationChannelPreferenceId(user, "CHAT", "TELEGRAM"));
        assertNotEquals(id, new NotificationChannelPreferenceId());
        assertNotEquals(id, "id");
    }
}
