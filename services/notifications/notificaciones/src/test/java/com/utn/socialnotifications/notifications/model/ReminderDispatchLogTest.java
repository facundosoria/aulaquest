package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReminderDispatchLogTest {

    private final UUID logId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final ReminderEventType eventType = ReminderEventType.PENDING_TOUR;
    private final Instant now = Instant.now();

    @Test
    void instantiatesCorrectlyWithValidFields() {
        ReminderDispatchLog log = new ReminderDispatchLog(logId, studentId, eventType, now);

        assertEquals(logId, log.getId());
        assertEquals(studentId, log.getStudentId());
        assertEquals(eventType, log.getEventType());
        assertEquals(now, log.getSentAt());
    }

    @Test
    void rejectsNullParametersInConstructor() {
        assertThrows(NullPointerException.class, () ->
                new ReminderDispatchLog(null, studentId, eventType, now));
        assertThrows(NullPointerException.class, () ->
                new ReminderDispatchLog(logId, null, eventType, now));
        assertThrows(NullPointerException.class, () ->
                new ReminderDispatchLog(logId, studentId, null, now));
        assertThrows(NullPointerException.class, () ->
                new ReminderDispatchLog(logId, studentId, eventType, null));
    }

    @Test
    void verifiesEqualsAndHashCodeContract() {
        ReminderDispatchLog log1 = new ReminderDispatchLog(logId, studentId, eventType, now);
        ReminderDispatchLog log2 = new ReminderDispatchLog(logId, UUID.randomUUID(), ReminderEventType.INCOMPLETE_PROFILE, now);
        ReminderDispatchLog log3 = new ReminderDispatchLog(UUID.randomUUID(), studentId, eventType, now);

        assertTrue(log1.equals(log1));
        assertEquals(log1, log2);
        assertNotEquals(log3, log1);
        assertNotNull(log1);
        assertNotEquals(new Object(), log1);
        assertEquals(log1.hashCode(), log2.hashCode());
    }

    @Test
    void verifiesToString() {
        ReminderDispatchLog log = new ReminderDispatchLog(logId, studentId, eventType, now);
        String stringRepresentation = log.toString();

        assertNotNull(stringRepresentation);
        assertTrue(stringRepresentation.contains(logId.toString()));
        assertTrue(stringRepresentation.contains(studentId.toString()));
        assertTrue(stringRepresentation.contains(eventType.name()));
    }
}
