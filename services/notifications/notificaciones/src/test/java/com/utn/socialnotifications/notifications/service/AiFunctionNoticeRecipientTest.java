package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Each AI mode-per-function notice (ADR-032) creates one notice for the user in recipient_user_id. */
class AiFunctionNoticeRecipientTest {

    private static final List<String> EVENT_TYPES = List.of(
            "AI_TEACHER_KEY_SUSPENDED", "AI_TEACHER_KEY_NO_BALANCE", "AI_TEACHER_KEY_REPLACED",
            "AI_TEACHER_KEY_AUTO_DEACTIVATED", "AI_FALLBACK_USED", "AI_FALLBACK_CAP_REACHED",
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED", "AI_FUNCTION_MODE_CHANGED",
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION", "AI_GRADING_MOVED_TO_MANUAL");
    private static final UUID RECIPIENT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID OTHER_USER = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    void everyNoticeGoesOnlyToTheRecipientUser() {
        for (String eventType : EVENT_TYPES) {
            assertEquals(RecipientPolicy.RECIPIENT_USER, RecipientPolicy.forEventType(eventType), eventType);

            List<UUID> recipients = resolver.resolve(EventEnvelope.create(eventType, "llm-service",
                    Organizations.ORG_A, Map.of(
                            "recipient_user_id", RECIPIENT.toString(),
                            "student_id", OTHER_USER.toString(),
                            "docente_id", OTHER_USER.toString())));

            assertEquals(List.of(RECIPIENT), recipients, eventType);
        }
    }

    @Test
    void missingRecipientResolvesNobody() {
        for (String eventType : EVENT_TYPES) {
            assertTrue(resolver.resolve(EventEnvelope.create(eventType, "llm-service", Organizations.ORG_A,
                    Map.of("function_name", "Tutor"))).isEmpty(), eventType);
        }
    }
}
