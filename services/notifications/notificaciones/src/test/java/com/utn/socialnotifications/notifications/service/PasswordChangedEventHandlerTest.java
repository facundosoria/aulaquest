package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PasswordChangedEventHandlerTest {

    private SecurityNotificationService securityNotificationService;
    private PasswordChangedEventHandler handler;

    @BeforeEach
    void setUp() {
        securityNotificationService = mock(SecurityNotificationService.class);
        handler = new PasswordChangedEventHandler(securityNotificationService);
    }

    @Test
    void handlesValidEventSuccessfully() {
        UUID studentId = UUID.randomUUID();
        Instant now = Instant.now();
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, now);

        handler.handle(event);

        verify(securityNotificationService).processPasswordChange(event);
    }

    @Test
    void rejectsNullEvent() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(null));
    }

    @Test
    void rejectsEventWithoutStudentId() {
        Instant now = Instant.now();
        assertThrows(NullPointerException.class, () -> new PasswordChangedEvent(null, Organizations.ORG_A, now));
    }

    @Test
    void rejectsEventWithoutOrganization() {
        UUID studentId = UUID.randomUUID();
        Instant now = Instant.now();
        assertThrows(NullPointerException.class, () -> new PasswordChangedEvent(studentId, null, now));
    }

    @Test
    void rejectsEventWithoutChangedAt() {
        UUID studentId = UUID.randomUUID();
        assertThrows(NullPointerException.class, () -> new PasswordChangedEvent(studentId, Organizations.ORG_A, null));
    }

    @Test
    void gettersReturnProvidedValues() {
        UUID studentId = UUID.randomUUID();
        Instant now = Instant.now();
        PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, now);

        assertEquals(studentId, event.studentId());
        assertEquals(now, event.changedAt());
    }
}
