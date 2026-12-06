package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.services.content.MaterialIndexingService;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Covers the results llm-service publishes about a material, as they travel in snake_case. */
class MaterialIndexingResultConsumerTest {

    private static final UUID MATERIAL = UUID.randomUUID();

    private MaterialIndexingService indexing;

    private MaterialIndexingResultConsumer consumer;

    @BeforeEach
    void setUp() {
        indexing = mock(MaterialIndexingService.class);
        consumer = new MaterialIndexingResultConsumer(new KafkaEventWire(), indexing,
                KafkaInboxTestExecutor.executingEffects());
    }

    @Test
    void storesAnIndexedMaterial() {
        consumer.consume(event("MATERIAL_INDEXED", 1,
                "{\"material_id\":\"" + MATERIAL + "\",\"version\":1,\"chunk_count\":42}"));

        verify(indexing).indexed(MATERIAL, 1);
    }

    @Test
    void rejectsAResultWithoutOrganizationInsteadOfAssumingOne() {
        String message = event("MATERIAL_INDEXED", 1,
                "{\"material_id\":\"" + MATERIAL + "\",\"version\":1,\"chunk_count\":42}")
                .replace("\"organization_id\":\"" + TestOrganization.ID + "\",", "");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verifyNoInteractions(indexing);
    }

    @Test
    void storesTheReasonOfAFailedMaterial() {
        consumer.consume(event("MATERIAL_INDEXING_FAILED", 1,
                "{\"material_id\":\"" + MATERIAL + "\",\"version\":1,\"failure_reason\":\"HASH_MISMATCH\"}"));

        verify(indexing).failed(MATERIAL, 1, "HASH_MISMATCH", null, null);
    }

    @Test
    void storesTheDetailOfAFailedMaterial() {
        consumer.consume(event("MATERIAL_INDEXING_FAILED", 1,
                "{\"material_id\":\"" + MATERIAL + "\",\"version\":1,\"failure_reason\":\"HASH_MISMATCH\","
                        + "\"sub_reason\":\"DECLARED_HASH_DIFFERS\",\"human_hint\":\"Volvé a subir el archivo\"}"));

        verify(indexing).failed(MATERIAL, 1, "HASH_MISMATCH",
                "DECLARED_HASH_DIFFERS", "Volvé a subir el archivo");
    }

    @Test
    void ignoresTheOtherEventsOfTheTopic() {
        consumer.consume(event("CALIBRATION_APPROVED", 1, "{\"course_cohort_id\":\"" + MATERIAL + "\"}"));

        verifyNoInteractions(indexing);
    }

    @Test
    void ignoresFieldsItDoesNotKnow() {
        consumer.consume(event("MATERIAL_INDEXED", 1,
                "{\"material_id\":\"" + MATERIAL + "\",\"version\":1,\"chunk_count\":1,\"trace\":\"x\"}"));

        verify(indexing).indexed(MATERIAL, 1);
    }

    @Test
    void rejectsAnUnsupportedVersion() {
        String message = event("MATERIAL_INDEXED", 2, "{\"material_id\":\"" + MATERIAL + "\",\"version\":1}");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));

        verifyNoInteractions(indexing);
    }

    @Test
    void rejectsAResultWithoutMaterialId() {
        String message = event("MATERIAL_INDEXED", 1, "{\"version\":1,\"chunk_count\":3}");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));

        verifyNoInteractions(indexing);
    }

    @Test
    void rejectsAResultWithoutPayload() {
        String message = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"MATERIAL_INDEXED\","
                + "\"event_version\":1,\"timestamp\":\"2026-10-10T12:00:00Z\",\"producer\":\"tema-07\"}";

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
    }

    @Test
    void rejectsAMessageThatIsNotJson() {
        assertThrows(IllegalArgumentException.class, () -> consumer.consume("no es json"));
    }

    private static String event(String type, int version, String payload) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + type
                + "\",\"event_version\":" + version + ",\"timestamp\":\"2026-10-10T12:00:00Z\","
                + "\"producer\":\"tema-07-llm-service\",\"organization_id\":\"" + TestOrganization.ID
                + "\",\"payload\":" + payload + "}";
    }
}
