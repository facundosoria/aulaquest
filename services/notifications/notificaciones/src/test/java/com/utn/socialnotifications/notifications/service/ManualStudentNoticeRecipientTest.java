package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManualStudentNoticeRecipientTest {

    private static final String EVENT_TYPE = "MANUAL_STUDENT_NOTICE_REQUESTED";
    private static final String PRODUCER = "tema-12-backoffice";
    private static final UUID STUDENT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID ADMIN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    void noticeGoesOnlyToTheStudent() {
        assertEquals(RecipientPolicy.STUDENT, RecipientPolicy.forEventType(EVENT_TYPE));

        List<UUID> recipients = resolver.resolve(EventEnvelope.create(EVENT_TYPE, PRODUCER, Organizations.ORG_A, Map.of(
                "student_id", STUDENT.toString(),
                "sent_by", "docente_username",
                "reason", "Te recordamos que tenés evaluaciones pendientes.")));

        assertEquals(List.of(STUDENT), recipients);
    }

    @Test
    void camelCaseStudentIdIsNotResolved() {
        List<UUID> recipients = resolver.resolve(EventEnvelope.create(EVENT_TYPE, PRODUCER, Organizations.ORG_A, Map.of(
                "studentId", STUDENT.toString())));

        assertTrue(recipients.isEmpty());
    }
}
