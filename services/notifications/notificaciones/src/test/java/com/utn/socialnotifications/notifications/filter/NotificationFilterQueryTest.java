package com.utn.socialnotifications.notifications.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationFilterQueryTest {

    private static NotificationFilterQuery query(final List<String> categories, final String category) {
        return new NotificationFilterQuery(categories, category, null, null, null, null);
    }

    @Test
    @DisplayName("The categories list takes precedence over the single category alias")
    void categoriesWin() {
        assertEquals(List.of("MENSAJES"), query(List.of("MENSAJES"), "DESAFIOS").effectiveCategories());
    }

    @Test
    @DisplayName("The single category alias is used, trimmed, when categories is null or empty")
    void aliasFallback() {
        assertEquals(List.of("DESAFIOS"), query(null, "  DESAFIOS ").effectiveCategories());
        assertEquals(List.of("DESAFIOS"), query(List.of(), "DESAFIOS").effectiveCategories());
    }

    @Test
    @DisplayName("No usable category yields an empty list")
    void noCategory() {
        assertTrue(query(null, null).effectiveCategories().isEmpty());
        assertTrue(query(List.of(), "   ").effectiveCategories().isEmpty());
    }

    @Test
    @DisplayName("The legacy constructor leaves the alias unset")
    void legacyConstructor() {
        final NotificationFilterQuery legacy =
                new NotificationFilterQuery(List.of("SUBASTAS"), true, "2026-10-01", "2026-10-15", "parcial");
        assertEquals(null, legacy.category());
        assertEquals(List.of("SUBASTAS"), legacy.effectiveCategories());
        assertEquals("parcial", legacy.q());
    }
}
