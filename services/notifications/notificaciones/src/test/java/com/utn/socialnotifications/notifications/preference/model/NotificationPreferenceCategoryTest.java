package com.utn.socialnotifications.notifications.preference.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** Comunidad is a standard category of its own, no longer folded into Sistema (#379). */
class NotificationPreferenceCategoryTest {

    @Test
    void comunidadIsAStandardCategoryWithItsAliases() {
        assertTrue(NotificationPreferenceCategory.ALL.contains(NotificationPreferenceCategory.COMUNIDAD));
        assertEquals("COMUNIDAD", NotificationPreferenceCategory.toStandardCategory("comunidad"));
        assertEquals("COMUNIDAD", NotificationPreferenceCategory.toStandardCategory("COMMUNITY"));
        assertEquals("COMUNIDAD", NotificationPreferenceCategory.toPalCategory("COMMUNITY"));
    }

    @Test
    void comunidadFiltersTheCommunityCatalogCodeOnly() {
        assertEquals(Set.of("COMMUNITY"), NotificationPreferenceCategory.catalogCodesOf("COMUNIDAD"));
        assertEquals(Set.of("SYSTEM", "ACCOUNT", "OTHER", "BIENESTAR"),
                NotificationPreferenceCategory.catalogCodesOf("SISTEMA"));
    }
}
