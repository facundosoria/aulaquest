package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PracticalRetestRecipientTest {

    private static final String TYPE = "PRACTICAL_RETEST_FINISHED";
    private static final String PRODUCER = "practical-challenge-service";
    private static final UUID PROFESSOR = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID STUDENT = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    @Test
    void policyIsDocenteOnly() {
        assertEquals(RecipientPolicy.DOCENTE, RecipientPolicy.forEventType(TYPE));
    }

    @Test
    void goesToTheDocenteInTheCamelCasePayloadNeverToTheStudent() {
        List<UUID> recipients = resolver.resolve(EventEnvelope.create(TYPE, PRODUCER, Organizations.ORG_A, Map.of(
                "challengeId", "c1",
                "batchId", "b1",
                "docenteId", PROFESSOR.toString(),
                "student_id", STUDENT.toString(),
                "rising", 3, "falling", 2, "unchanged", 5, "failed", 1, "total", 11)));

        assertEquals(List.of(PROFESSOR), recipients);
    }

    @Test
    void missingDocenteResolvesNobody() {
        assertTrue(resolver.resolve(EventEnvelope.create(TYPE, PRODUCER, Organizations.ORG_A,
                Map.of("challengeId", "c1", "student_id", STUDENT.toString()))).isEmpty());
    }
}
