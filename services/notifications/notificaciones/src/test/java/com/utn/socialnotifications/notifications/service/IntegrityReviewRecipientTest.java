package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IntegrityReviewRecipientTest {

    private static final String EVENT_TYPE = "INTEGRITY_REVIEW_REQUESTED";
    private static final String PRODUCER = "theoretical-challenge-service";
    private static final UUID STUDENT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID ADMIN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    void noticeGoesOnlyToTheStudent() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("student_id", STUDENT.toString());
        payload.put("course_id", null);
        payload.put("challenge_title", null);
        payload.put("teacher_name", null);
        payload.put("message", "Please come to my office hours.");

        assertEquals(RecipientPolicy.STUDENT, RecipientPolicy.forEventType(EVENT_TYPE));
        assertEquals(List.of(STUDENT), resolver.resolve(EventEnvelope.create(EVENT_TYPE, PRODUCER, Organizations.ORG_A, payload)));
    }

    @Test
    void missingStudentIdResolvesNobody() {
        assertTrue(resolver.resolve(EventEnvelope.create(EVENT_TYPE, PRODUCER, Organizations.ORG_A, Map.of("message", "Please come to my office hours."))).isEmpty());
    }
}
