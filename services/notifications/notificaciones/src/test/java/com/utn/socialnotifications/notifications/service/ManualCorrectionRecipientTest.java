package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManualCorrectionRecipientTest {

    private static final List<String> EVENT_TYPES = List.of(
            "MANUAL_CORRECTION_DUE_SOON",
            "MANUAL_CORRECTION_HANDED_TO_AI",
            "MANUAL_CORRECTION_WITHOUT_SUGGESTION");
    private static final String PRODUCER = "theoretical-challenge-service";
    private static final String TARGET_URL = "/challenges/theoretical/corrections";
    private static final UUID PROFESSOR = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID OTHER_USER = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final UUID ADMIN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    void everyNoticeGoesOnlyToTheProfessor() {
        for (String eventType : EVENT_TYPES) {
            assertEquals(RecipientPolicy.RECIPIENT_USER, RecipientPolicy.forEventType(eventType), eventType);

            List<UUID> recipients = resolver.resolve(EventEnvelope.create(eventType, PRODUCER, Organizations.ORG_A, Map.of(
                    "recipient_user_id", PROFESSOR.toString(),
                    "student_id", OTHER_USER.toString(),
                    "docente_id", OTHER_USER.toString())));

            assertEquals(List.of(PROFESSOR), recipients, eventType);
        }
    }

    @Test
    void missingRecipientResolvesNobody() {
        assertTrue(resolver.resolve(EventEnvelope.create("MANUAL_CORRECTION_DUE_SOON", PRODUCER, Organizations.ORG_A, Map.of("professor_id", PROFESSOR.toString()))).isEmpty());
    }

    @Test
    void payloadTargetUrlBecomesTheBellLink() throws Exception {
        EventEnvelope<?> envelope = EventEnvelope.create("MANUAL_CORRECTION_HANDED_TO_AI", PRODUCER, Organizations.ORG_A, Map.of(
                "recipient_user_id", PROFESSOR.toString(),
                "with_suggestion_count", 2,
                "target_url", TARGET_URL));

        Notification notification = Notification.rendered(envelope, PROFESSOR, Organizations.ORG_A, "t", "b", new ObjectMapper());
        String metadataUrl = new ObjectMapper().readTree(notification.getMetadata()).path("target_url").asText();

        assertEquals(TARGET_URL, TargetUrlNormalizer.normalize(metadataUrl));
    }
}
