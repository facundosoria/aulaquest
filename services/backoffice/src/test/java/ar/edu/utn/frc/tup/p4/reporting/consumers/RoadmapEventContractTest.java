package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The messages of the Roadmap contract (tpi-roadmap docs/contracts/roadmap-events-v1.md,
 * tpi-roadmap#360) through the real ingestion and organization resolver: what
 * the data monitor does with each one once INGESTION_T10_ENABLED is on.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Roadmap (T10) contract: ingestion of roadmap.events")
class RoadmapEventContractTest {

    private static final String TOPIC = "roadmap.events";

    private static final String ORGANIZATION = "450e6922-983f-442c-b468-c0adb38dde85";

    private static final String STUDENT = "982ece9f-5011-4665-9fa1-61f26b76d86a";

    // Real message of the contract (captured from Roadmap's OutboxService on 2026-10-28).
    private static final String NODE_COMPLETED = "{\"event_id\":\"5db61343-6968-4adc-ba44-eec30ebfd959\","
            + "\"event_type\":\"NODE_COMPLETED\",\"event_version\":1,"
            + "\"timestamp\":\"2026-10-29T00:10:16.446930500Z\",\"producer\":\"tema-10-roadmap-service\","
            + "\"organization_id\":\"" + ORGANIZATION + "\",\"payload\":{"
            + "\"course_id\":\"21a38868-1450-4c04-b31a-718eeea6d87f\",\"student_id\":\"" + STUDENT + "\","
            + "\"node_id\":\"14e6dbe5-6e07-4f15-b288-8bb02626b056\","
            + "\"challenge_id\":\"672748ff-a831-4256-9d37-dbe86fdec35e\","
            + "\"section_id\":\"0fdadbbe-8c3b-4858-9bac-ed57242d4fef\"}}";

    // Same event as an instance built from Roadmap's main (3.0.0) sends it: no organization.
    private static final String NODE_COMPLETED_WITHOUT_ORGANIZATION = NODE_COMPLETED
            .replace("\"organization_id\":\"" + ORGANIZATION + "\",", "");

    private static final String CATALOG_DECLARED = "{\"event_id\":\"0b7f3c1e-2d4a-4c5b-9e6f-7a8b9c0d1e2f\","
            + "\"event_type\":\"PARAMETER_CATALOG_DECLARED\",\"event_version\":1,"
            + "\"timestamp\":\"2026-10-29T00:00:01Z\",\"producer\":\"tema-10-roadmap-service\","
            + "\"payload\":{\"owner_microservice\":\"T10_ROADMAP\",\"catalog_version\":1,\"parameters\":[]}}";

    @Mock
    private OrganizationStatusRepository organizationStatusRepository;

    @Mock
    private CourseOrganizationGuard courseOrganizationGuard;

    @Mock
    private ProcessedEventRegistry processedEventRegistry;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    private RoadmapEventConsumer consumer;

    @BeforeEach
    void setUp() {
        lenient().when(organizationStatusRepository.isActive(UUID.fromString(ORGANIZATION))).thenReturn(true);
        lenient().when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(true);
        RawEnvelopeIngestor ingestor = new RawEnvelopeIngestor(
                new ObjectMapper().registerModule(new JavaTimeModule()),
                new KafkaOrganizationResolver(organizationStatusRepository), courseOrganizationGuard,
                processedEventRegistry, deadLetterPublisher, ingestionRecorder, new SimpleMeterRegistry());
        consumer = new RoadmapEventConsumer(ingestor);
    }

    // Outbox messages carry the organization as a Kafka header too.
    private static ConsumerRecord<String, String> record(String value, boolean organizationHeader) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 0L, STUDENT, value);
        if (organizationHeader) {
            record.headers().add("organization_id", ORGANIZATION.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    @Test
    @DisplayName("NODE_COMPLETED of the contract, with its organization, is stored as processed for T10")
    void onRoadmapEvent_contractMessage_isProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);

        // WHEN
        consumer.onRoadmapEvent(record(NODE_COMPLETED, true));

        // THEN
        verify(processedEventRegistry).shouldProcess(UUID.fromString(ORGANIZATION),
                "5db61343-6968-4adc-ba44-eec30ebfd959", "NODE_COMPLETED", TOPIC,
                RoadmapEventConsumer.CONSUMER_NAME);
        verify(ingestionRecorder).record(eq(RoadmapEventConsumer.SOURCE_TEAM), eq(TOPIC), any(),
                eq(IngestionOutcome.PROCESSED));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    // contratos-kafka v12: organization_id is mandatory in a tenant event, so
    // the Backoffice does not accept the 3.0.0 form Roadmap asked to tolerate.
    @Test
    @DisplayName("NODE_COMPLETED without organization (Roadmap main 3.0.0) goes to the DLT and shows as an error")
    void onRoadmapEvent_withoutOrganization_isDeadLetteredAsMismatch() {
        // WHEN
        consumer.onRoadmapEvent(record(NODE_COMPLETED_WITHOUT_ORGANIZATION, false));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(STUDENT), eq(NODE_COMPLETED_WITHOUT_ORGANIZATION),
                anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason()
                == IngestionFailureReason.ORGANIZATION_MISMATCH && report.deadLettered()));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("PARAMETER_CATALOG_DECLARED, global and without organization, is neither stored nor an error")
    void onRoadmapEvent_catalogDeclared_isSkippedWithoutError() {
        // WHEN
        consumer.onRoadmapEvent(record(CATALOG_DECLARED, false));

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }
}
