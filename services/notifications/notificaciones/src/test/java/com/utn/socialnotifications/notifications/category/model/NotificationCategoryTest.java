package com.utn.socialnotifications.notifications.category.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class NotificationCategoryTest {

    private final Instant created = Instant.parse("2026-10-01T00:00:00Z");
    private final Instant later = Instant.parse("2026-10-02T00:00:00Z");

    @Test
    void newCategoryIsActiveAndNotSystem() {
        NotificationCategory category = new NotificationCategory("EXAMS", "Exámenes", 70, "admin", created);

        assertTrue(category.isActive());
        assertFalse(category.isSystemDefined());
        assertEquals(created, category.getUpdatedAt());
    }

    @Test
    void editChangesOnlyGivenFieldsAndStampsTheAdmin() {
        NotificationCategory category = new NotificationCategory("EXAMS", "Exámenes", 70, "admin", created);

        assertTrue(category.edit(null, 5, null, "other-admin", later));

        assertEquals("Exámenes", category.getDefaultLabel());
        assertEquals(5, category.getSortOrder());
        assertEquals("other-admin", category.getUpdatedBy());
        assertEquals(later, category.getUpdatedAt());
    }

    @Test
    void editWithSameValuesReportsNoChange() {
        NotificationCategory category = new NotificationCategory("EXAMS", "Exámenes", 70, "admin", created);

        assertFalse(category.edit("Exámenes", 70, true, "other-admin", later));
        assertEquals("admin", category.getUpdatedBy());
    }

    @Test
    void mappingMoveToSameCategoryIsANoOp() {
        NotificationTypeCategory mapping = new NotificationTypeCategory("EXPORT_READY", "SYSTEM", "admin", created);

        assertFalse(mapping.moveTo("SYSTEM", "other", later));
        assertTrue(mapping.moveTo("COURSES", "other", later));
        assertEquals("COURSES", mapping.getCategoryCode());
    }

    @Test
    void codeFormatAcceptsScreamingSnakeCaseOnly() {
        assertTrue(CategorySpecs.isValidCode("CHAT_APPEAL_OPENED"));
        assertFalse(CategorySpecs.isValidCode("chat"));
        assertFalse(CategorySpecs.isValidCode("1CHAT"));
        assertFalse(CategorySpecs.isValidCode("A".repeat(51)));
        assertFalse(CategorySpecs.isValidCode(null));
    }
}
