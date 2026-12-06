package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StudentProfileStatusTest {

    @Test
    void default_constructor_and_identity_methods_work() {
        StudentProfileStatus empty = new StudentProfileStatus();
        UUID studentId = UUID.randomUUID();
        StudentProfileStatus first = new StudentProfileStatus(studentId, Organizations.ORG_A, null, false, null, true,
                Instant.parse("2026-10-01T10:00:00Z"));
        StudentProfileStatus same = new StudentProfileStatus(studentId, Organizations.ORG_A, null, true, null, false,
                Instant.parse("2026-10-01T11:00:00Z"));

        assertNotNull(empty);
        assertEquals(first, first);
        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertNotEquals(first, empty);
        assertNotEquals(first, "student");
        assertTrue(first.toString().contains(studentId.toString()));
    }

    @Test
    void mutation_methods_require_timestamps() {
        StudentProfileStatus status = new StudentProfileStatus(UUID.randomUUID(), Organizations.ORG_A, null, false, null, true,
                Instant.parse("2026-10-01T10:00:00Z"));

        assertThrows(NullPointerException.class, () -> status.markProfileCompleted(null));
        assertThrows(NullPointerException.class, () -> status.markTourCompleted(null));
        assertThrows(NullPointerException.class, () -> status.deactivate(null));
    }
}
