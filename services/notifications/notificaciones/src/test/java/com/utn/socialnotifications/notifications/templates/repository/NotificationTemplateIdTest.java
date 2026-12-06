package com.utn.socialnotifications.notifications.templates.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NotificationTemplateIdTest {

    @Test
    void equalWhenBothComponentsMatch() {
        NotificationTemplateId a = new NotificationTemplateId("TPL", 1);
        NotificationTemplateId b = new NotificationTemplateId("TPL", 1);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(a, a);
    }

    @Test
    void differentWhenAnyComponentDiffers() {
        NotificationTemplateId base = new NotificationTemplateId("TPL", 1);
        assertNotEquals(base, new NotificationTemplateId("TPL", 2));
        assertNotEquals(base, new NotificationTemplateId("OTHER", 1));
        assertNotEquals(base, null);
        assertNotEquals(base, "TPL:1");
    }

    @Test
    void usableAsHashKey() {
        Set<NotificationTemplateId> keys = new HashSet<>();
        keys.add(new NotificationTemplateId("TPL", 1));
        keys.add(new NotificationTemplateId("TPL", 1));
        keys.add(new NotificationTemplateId("TPL", 2));
        assertEquals(2, keys.size());
    }

    @Test
    void exposesItsComponents() {
        NotificationTemplateId id = new NotificationTemplateId("TPL", 3);
        assertEquals("TPL", id.getTemplateId());
        assertEquals(3, id.getVersion());
    }
}
