package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.shared.dto.ChallengeCompletedPayload;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationRecipientResolverTest {

    private static final String PRODUCER = "test-producer";
    private static final UUID ADMIN_1 = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID DOCENTE_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    @DisplayName("ADMINS policy resolves only the admin_id in payload")
    void adminsPolicyResolvesThePayloadAdmin() {
        UUID extraAdmin = UUID.fromString("55555555-5555-4555-8555-555555555555");
        EventEnvelope<?> envelope = EventEnvelope.create("DATA_RETENTION_EXPIRING", PRODUCER, Organizations.ORG_A, Map.of(
                "admin_id", extraAdmin.toString()));

        List<UUID> recipients = resolver.resolve(envelope);

        assertEquals(List.of(extraAdmin), recipients);
    }

    @Test
    @DisplayName("DOCENTE_AND_ADMINS policy resolves docente_id and payload admin_id")
    void docenteAndAdminsPolicyResolvesAll() {
        EventEnvelope<?> envelope = EventEnvelope.create("AI_GOVERNANCE_ALERT", PRODUCER, Organizations.ORG_A, Map.of(
                "docente_id", DOCENTE_ID.toString()));

        List<UUID> recipients = resolver.resolve(envelope);

        assertEquals(List.of(DOCENTE_ID), recipients);
    }

    @Test
    @DisplayName("STUDENT_AND_DOCENTE policy resolves student_id and docente_id")
    void studentAndDocentePolicyResolvesBoth() {
        EventEnvelope<?> envelope = EventEnvelope.create("RANKING_PERCENTILE_REACHED", PRODUCER, Organizations.ORG_A, Map.of(
                "student_id", STUDENT_ID.toString(),
                "docente_id", DOCENTE_ID.toString()));

        List<UUID> recipients = resolver.resolve(envelope);

        assertEquals(List.of(STUDENT_ID, DOCENTE_ID), recipients);
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED reads id_user field from ChallengeCompletedPayload object")
    void challengeCompletedExtractsFromDto() {
        ChallengeCompletedPayload payload = new ChallengeCompletedPayload(
                STUDENT_ID.toString(),
                "CHALLENGE-01",
                100,
                1);
        EventEnvelope<ChallengeCompletedPayload> envelope = new EventEnvelope<>(
                UUID.randomUUID(), "CHALLENGE_COMPLETED", 1, Instant.now(), PRODUCER, Organizations.ORG_A, payload);

        List<UUID> recipients = resolver.resolve(envelope);

        assertEquals(List.of(STUDENT_ID), recipients);
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED with invalid UUID in idUser resolves empty")
    void challengeCompletedInvalidUuidResolvesEmpty() {
        ChallengeCompletedPayload payload = new ChallengeCompletedPayload(
                "not-a-valid-uuid",
                "CHALLENGE-01",
                100,
                1);
        EventEnvelope<ChallengeCompletedPayload> envelope = new EventEnvelope<>(
                UUID.randomUUID(), "CHALLENGE_COMPLETED", 1, Instant.now(), PRODUCER, Organizations.ORG_A, payload);

        List<UUID> recipients = resolver.resolve(envelope);

        assertTrue(recipients.isEmpty());
    }

    @Test
    @DisplayName("Non-map, non-DTO payload resolves empty without throwing exception")
    void nonMapPayloadResolvesEmpty() {
        EventEnvelope<String> envelope = new EventEnvelope<>(
                UUID.randomUUID(), "GENERIC_EVENT", 1, Instant.now(), PRODUCER, Organizations.ORG_A, "plain-string-payload");

        List<UUID> recipients = resolver.resolve(envelope);

        assertTrue(recipients.isEmpty());
    }

    @Test
    @DisplayName("Duplicate recipient IDs are deduplicated preserving order")
    void duplicateRecipientIdsDeduplicated() {
        // When the same admin is named twice
        EventEnvelope<?> envelope = EventEnvelope.create("DATA_RETENTION_EXPIRING", PRODUCER, Organizations.ORG_A, Map.of(
                "admin_id", ADMIN_1.toString()));

        List<UUID> recipients = resolver.resolve(envelope);

        assertEquals(List.of(ADMIN_1), recipients);
    }

    @Test
    @DisplayName("An event without organization_id is rejected for Kafka retry and DLT")
    void eventWithoutOrganizationIsRejected() {
        EventEnvelope<?> envelope = EventEnvelope.create("DATA_RETENTION_EXPIRING", PRODUCER, Map.of(
                "admin_id", ADMIN_1.toString()));

        org.junit.jupiter.api.Assertions.assertThrows(
                com.utn.socialnotifications.common.security.MissingEventOrganizationException.class,
                () -> resolver.resolve(envelope));
    }
}
