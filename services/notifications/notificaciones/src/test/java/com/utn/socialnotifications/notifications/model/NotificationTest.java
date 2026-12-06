package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final UUID recipientId = UUID.randomUUID();

    @Test
    void bodyIsBuiltFromPayload() {
        EventEnvelope<Map<String, Integer>> envelope = EventEnvelope.create(
                "CHALLENGE_COMPLETED", "tema-03-challenges", Organizations.ORG_A, Map.of("points", 25));

        Notification notification = Notification.from(envelope, recipientId, Organizations.ORG_A, objectMapper);

        assertEquals("CHALLENGE_COMPLETED", notification.getEventType());
        assertEquals(recipientId, notification.getRecipientId());
        assertEquals("CHALLENGE_COMPLETED", notification.getTitle());
        assertTrue(notification.getBody().contains("25"), "body should carry the payload, got: " + notification.getBody());
        assertTrue(notification.getMetadata().contains("25"),
                "metadata should carry the payload, got: " + notification.getMetadata());
    }

    @Test
    void nullPayloadYieldsEmptyBodyAndNullMetadata() {
        EventEnvelope<Map<String, Integer>> envelope =
                new EventEnvelope<>(java.util.UUID.randomUUID(), "SYSTEM_ALERT", 1,
                        java.time.Instant.now(), "tema-11-social-notifications", Organizations.ORG_A, null);

        Notification notification = Notification.from(envelope, recipientId, Organizations.ORG_A, objectMapper);

        assertEquals("", notification.getBody());
        assertNull(notification.getMetadata());
    }

    @Test
    void bodyIsTruncatedToColumnLengthButMetadataIsNot() {
        String longVariable = "x".repeat(2000);
        EventEnvelope<Map<String, String>> envelope = EventEnvelope.create(
                "CHALLENGE_COMPLETED", "tema-03-challenges", Organizations.ORG_A, Map.of("details", longVariable));

        Notification notification = Notification.from(envelope, recipientId, Organizations.ORG_A, objectMapper);

        assertEquals(500, notification.getBody().length());
        assertTrue(notification.getMetadata().length() > 500,
                "metadata should keep the full payload for the templating engine");
    }
}
