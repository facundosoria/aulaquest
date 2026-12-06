package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EnvelopeProjection;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class RawEnvelopeIngestorTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final String EVENT_ID = "4b1e2c3d-0008-4a5b-8c6d-000000000008";
    private static final String TOPIC = "accounting.events";
    private static final String TEAM = "T08";
    private static final String CONSUMER_NAME = "economy-transactions-consumer";
    private static final String VALID_ENVELOPE = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"BALANCE_CHANGED\","
            + "\"event_version\":1,\"timestamp\":\"2026-09-26T12:00:00Z\",\"producer\":\"tema-08-banco\","
            + "\"payload\":{\"student_id\":\"alu-1\",\"balance\":120}}";
    private static final String CATALOG_ENVELOPE = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"PARAMETER_CATALOG_DECLARED\","
            + "\"event_version\":1,\"timestamp\":\"2026-10-23T12:00:00Z\",\"producer\":\"tema-08-accounting-service\","
            + "\"payload\":{\"owner_microservice\":\"T08_ACCOUNTING\",\"catalog_version\":1,\"parameters\":[]}}";
    private static final String MALFORMED_ENVELOPE = "{ not a json }";
    private static final String MISSING_EVENT_ID = "{\"event_type\":\"BALANCE_CHANGED\",\"payload\":{}}";
    private static final String MISSING_EVENT_TYPE = "{\"event_id\":\"" + EVENT_ID + "\",\"payload\":{}}";

    @Mock
    private ProcessedEventRegistry processedEventRegistry;

    @Mock
    private KafkaOrganizationResolver organizationResolver;

    @Mock
    private CourseOrganizationGuard courseOrganizationGuard;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    @Mock
    private EnvelopeProjection projection;

    private RawEnvelopeIngestor ingestor;

    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        lenient().when(organizationResolver.resolve(any(), any()))
                .thenReturn(TestOrganizations.ORGANIZATION_ID);
        lenient().when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(true);
        ingestor = new RawEnvelopeIngestor(
                OBJECT_MAPPER, organizationResolver, courseOrganizationGuard, processedEventRegistry,
                deadLetterPublisher, ingestionRecorder, meterRegistry);
    }

    private static ConsumerRecord<String, String> record(String value) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, "alu-1", value);
    }

    @Test
    @DisplayName("Un envelope válido se deduplica con el consumer indicado y se registra como procesado")
    void ingest_validEnvelope_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(processedEventRegistry).shouldProcess(TestOrganizations.ORGANIZATION_ID,
                EVENT_ID, "BALANCE_CHANGED", TOPIC, CONSUMER_NAME);
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Un reenvío se registra como duplicado y no como procesado")
    void ingest_duplicate_recordsDuplicate() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(false);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("Un envelope mal formado va al DLT y se registra sin envelope")
    void ingest_malformedEnvelope_sendsToDltAndRecordsDeadLettered() {
        // WHEN
        ingestor.ingest(record(MALFORMED_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(MALFORMED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> TEAM.equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MALFORMED_ENVELOPE));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("Un envelope sin eventId va al DLT y no llega a la deduplicación")
    void ingest_missingEventId_sendsToDltAndRecordsDeadLettered() {
        // WHEN
        ingestor.ingest(record(MISSING_EVENT_ID), TEAM, CONSUMER_NAME);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(MISSING_EVENT_ID), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> TEAM.equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("An envelope without eventType goes to the DLT and never reaches the deduplication")
    void ingest_missingEventType_sendsToDltAndRecordsDeadLettered() {
        // WHEN
        ingestor.ingest(record(MISSING_EVENT_TYPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(MISSING_EVENT_TYPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> TEAM.equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("An accepted event type is deduplicated and recorded as processed")
    void ingest_acceptedEventType_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, Set.of("BALANCE_CHANGED", "OTHER"));

        // THEN
        verify(processedEventRegistry).shouldProcess(TestOrganizations.ORGANIZATION_ID,
                EVENT_ID, "BALANCE_CHANGED", TOPIC, CONSUMER_NAME);
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("An event type outside the accepted ones is ignored before its eventId is reserved")
    void ingest_eventTypeNotAccepted_isIgnoredWithoutStoring() {
        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, Set.of("SCORE_CALCULATED"));

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
        assertThat(drops(RawEnvelopeIngestor.REASON_TYPE_NOT_ACCEPTED)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("A malformed envelope of a source filtered by type is dropped, never copied to the shared DLT")
    void ingest_malformedEnvelopeWithAcceptedTypes_isDroppedWithoutDlt() {
        // WHEN
        ingestor.ingest(record(MALFORMED_ENVELOPE), TEAM, CONSUMER_NAME, Set.of("SCORE_CALCULATED"));

        // THEN
        verifyNoInteractions(deadLetterPublisher, ingestionRecorder, processedEventRegistry);
        assertThat(unreadableDrops()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("An envelope without eventId of a source filtered by type is dropped, never copied to the shared DLT")
    void ingest_missingEventIdWithAcceptedTypes_isDroppedWithoutDlt() {
        // WHEN
        ingestor.ingest(record(MISSING_EVENT_ID), TEAM, CONSUMER_NAME, Set.of("SCORE_CALCULATED"));

        // THEN
        verifyNoInteractions(deadLetterPublisher, ingestionRecorder, processedEventRegistry);
        assertThat(unreadableDrops()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("An organization mismatch of a source filtered by type is dropped by cause, never copied to the shared DLT")
    void ingest_untrustedOrganizationWithAcceptedTypes_isDroppedAsOrganizationMismatch() {
        // GIVEN
        when(organizationResolver.resolve(any(), any()))
                .thenThrow(new IllegalArgumentException("Event organization is unknown or suspended"));

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, Set.of("BALANCE_CHANGED"));

        // THEN
        verifyNoInteractions(deadLetterPublisher, ingestionRecorder, processedEventRegistry);
        assertThat(drops("organization_mismatch")).isEqualTo(1.0);
        assertThat(meterRegistry.find(RawEnvelopeIngestor.DROPPED_METRIC)
                .tag("reason", "unreadable").counter()).isNull();
    }

    @Test
    @DisplayName("A malformed envelope of a source without filter goes to the DLT and is not counted as dropped")
    void ingest_malformedEnvelopeWithoutFilter_isNotCountedAsDropped() {
        // WHEN
        ingestor.ingest(record(MALFORMED_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        assertThat(meterRegistry.find(RawEnvelopeIngestor.DROPPED_METRIC).counter()).isNull();
    }

    @Test
    @DisplayName("An empty accepted-type set behaves like no filter and processes the event")
    void ingest_emptyAcceptedTypeSet_treatsAsNoFilter() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, Set.of());

        // THEN
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("An envelope without a payload is still processed")
    void ingest_envelopeWithoutPayload_stillProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        String withoutPayload = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"BALANCE_CHANGED\"}";

        // WHEN
        ingestor.ingest(record(withoutPayload), TEAM, CONSUMER_NAME);

        // THEN
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    private double unreadableDrops() {
        return drops(RawEnvelopeIngestor.REASON_UNREADABLE);
    }

    private double drops(String reason) {
        return meterRegistry.get(RawEnvelopeIngestor.DROPPED_METRIC)
                .tag("source", TEAM).tag("reason", reason).counter().count();
    }

    @Test
    @DisplayName("A new event of a projected type is projected and recorded as processed")
    void ingest_projectedTypeUsable_projectsAndRecordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        when(projection.handles("BALANCE_CHANGED")).thenReturn(true);
        when(projection.isUsable(any())).thenReturn(true);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, projection);

        // THEN
        verify(projection).project(any());
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("An unusable projected payload goes to the DLT before its eventId is reserved, and is not stored")
    void ingest_projectedTypeUnusable_sendsToDltWithoutReservingTheEventId() {
        // GIVEN
        when(projection.handles("BALANCE_CHANGED")).thenReturn(true);
        when(projection.isUsable(any())).thenReturn(false);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, projection);

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, "alu-1", VALID_ENVELOPE, "unusable BALANCE_CHANGED payload");
        verify(ingestionRecorder).recordFailure(argThat(report -> TEAM.equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD
                && TestOrganizations.ORGANIZATION_ID.equals(report.organizationId())));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
        verifyNoInteractions(processedEventRegistry);
        verify(projection, never()).project(any());
    }

    @Test
    @DisplayName("A type the projection does not read is stored raw without projecting it")
    void ingest_typeNotProjected_recordsProcessedWithoutProjecting() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        when(projection.handles("BALANCE_CHANGED")).thenReturn(false);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, projection);

        // THEN
        verify(projection, never()).isUsable(any());
        verify(projection, never()).project(any());
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A duplicate of a projected type is never projected twice")
    void ingest_projectedTypeDuplicate_isNotProjected() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(false);
        when(projection.handles("BALANCE_CHANGED")).thenReturn(true);
        when(projection.isUsable(any())).thenReturn(true);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME, projection);

        // THEN
        verify(projection, never()).project(any());
        verify(ingestionRecorder).record(eq(TEAM), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
    }

    @Test
    @DisplayName("The NONE projection reads no type and accepts every payload")
    void none_anyType_handlesNothingAndAcceptsEverything() {
        // GIVEN / WHEN / THEN
        assertThat(EnvelopeProjection.NONE.handles("LIFE_CREDITED")).isFalse();
        assertThat(EnvelopeProjection.NONE.isUsable(null)).isTrue();
        EnvelopeProjection.NONE.project(null);
    }

    @Test
    @DisplayName("Una declaración de catálogo se ignora: no se deduplica, no se cuenta y no se descarta")
    void ingest_catalogDeclaration_isIgnoredBeforeAnyIngestionWork() {
        // WHEN
        ingestor.ingest(record(CATALOG_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
        assertThat(meterRegistry.getMeters()).isEmpty();
    }

    @Test
    @DisplayName("An event whose organization does not match its trusted context goes to the DLT as a failure without organization")
    void ingest_untrustedOrganization_recordsMismatchWithoutOrganization() {
        // GIVEN
        when(organizationResolver.resolve(any(), any()))
                .thenThrow(new IllegalArgumentException("Event organization does not match its Kafka header"));

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(VALID_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH
                && report.organizationId() == null && report.deadLettered()));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("An event whose course belongs to another organization goes to the DLT as a failure without organization")
    void ingest_courseOfAnotherOrganization_recordsMismatchWithoutOrganization() {
        // GIVEN
        when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(false);

        // WHEN
        ingestor.ingest(record(VALID_ENVELOPE), TEAM, CONSUMER_NAME);

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH
                && report.organizationId() == null));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("A malformed envelope keeps a diagnostic without the text of the record")
    void ingest_malformedEnvelopeWithSensitiveText_keepsOnlyASafeDiagnostic() {
        // GIVEN
        String value = "{\"event_id\":\"alumno@example.com\" \"event_type\":1}";

        // WHEN
        ingestor.ingest(record(value), TEAM, CONSUMER_NAME);

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.MALFORMED_ENVELOPE
                && report.detail() != null && !report.detail().contains("alumno@example.com")));
    }

}
