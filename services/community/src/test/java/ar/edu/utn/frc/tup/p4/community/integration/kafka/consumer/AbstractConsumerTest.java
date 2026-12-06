package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class AbstractConsumerTest {

    private static final String TOPIC = "courses.events";
    private static final String PRODUCER = "tema-14-community-service";

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private Acknowledgment acknowledgment;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        acknowledgment = mock(Acknowledgment.class);
    }

    private String envelopeJson(final String eventId,
                                final String producer,
                                final Integer version) throws Exception {
        return envelopeJson(eventId, producer, version, TestOrganizations.ORGANIZATION_ID);
    }

    private String envelopeJson(final String eventId,
                                final String producer,
                                final Integer version,
                                final UUID organizationId) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                "course.created",
                version,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                producer,
                objectMapper.valueToTree(Map.of("id", "c-1")),
                organizationId);
        return objectMapper.writeValueAsString(envelope);
    }

    @Test
    @DisplayName("Procesa y marca como procesado un evento valido nuevo y confirma el offset")
    void processesAndMarksValidEvent() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(processedEventRepository.markProcessed(eq(eventId), eq(TOPIC), eq(TestOrganizations.ORGANIZATION_ID)))
                .thenReturn(true);
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(eventId.toString(), PRODUCER, 1), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).hasSize(1);
        verify(processedEventRepository).markProcessed(eventId, TOPIC, TestOrganizations.ORGANIZATION_ID);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Descarta un duplicado por event_id sin procesar ni volver a marcar")
    void acknowledgesDuplicateWithoutProcessing() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(processedEventRepository.markProcessed(eq(eventId), eq(TOPIC), eq(TestOrganizations.ORGANIZATION_ID)))
                .thenReturn(false);
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(eventId.toString(), PRODUCER, 1), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).isEmpty();
        verify(processedEventRepository).markProcessed(eventId, TOPIC, TestOrganizations.ORGANIZATION_ID);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Descarta un evento de otro producer sin tocarlo siquiera")
    void acknowledgesEventFromDifferentProducer() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(UUID.randomUUID().toString(), "tema-OTRO-community-service", 1),
                TOPIC, acknowledgment);

        assertThat(consumer.payloads()).isEmpty();
        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Acepta cualquier producer cuando el producer esperado es null")
    void acceptsAnyProducerWhenExpectedIsNull() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(processedEventRepository.markProcessed(eq(eventId), eq(TOPIC), eq(TestOrganizations.ORGANIZATION_ID)))
                .thenReturn(true);
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, null, 1);

        consumer.handle(envelopeJson(eventId.toString(), "cualquier-producer", 1), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).hasSize(1);
        verify(processedEventRepository).markProcessed(eventId, TOPIC, TestOrganizations.ORGANIZATION_ID);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Retries an event without organization_id")
    void retriesEventWithoutOrganizationId() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        assertThatThrownBy(() -> consumer.handle(envelopeJson(UUID.randomUUID().toString(), PRODUCER, 1, null),
                TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing organization_id");

        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Retries an event without envelope organization_id even when the Kafka header has one")
    void headerDoesNotReplaceMissingEnvelopeOrganization() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        assertThatThrownBy(() -> consumer.handle(
                envelopeJson(UUID.randomUUID().toString(), PRODUCER, 1, null), TOPIC, acknowledgment,
                TestOrganizations.ORGANIZATION_ID.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing organization_id");

        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Descarta un evento con version distinta a la esperada")
    void acknowledgesEventWithUnexpectedVersion() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(UUID.randomUUID().toString(), PRODUCER, 2), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).isEmpty();
        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Descarta un evento sin version")
    void acknowledgesEventWithNullVersion() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(UUID.randomUUID().toString(), PRODUCER, null), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).isEmpty();
        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Descarta un evento sin event_id")
    void acknowledgesEventWithNullEventId() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        consumer.handle(envelopeJson(null, PRODUCER, 1), TOPIC, acknowledgment);

        assertThat(consumer.payloads()).isEmpty();
        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Lanza IllegalArgumentException ante un envelope JSON invalido y no confirma")
    void throwsOnMalformedJson() {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        assertThatThrownBy(() -> consumer.handle("{no-es-json", TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Failed to parse envelope");

        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Lanza IllegalArgumentException ante un event_id que no es UUID y no confirma")
    void throwsOnInvalidEventId() throws Exception {
        final RecordingConsumer consumer = new RecordingConsumer(
                objectMapper, processedEventRepository, PRODUCER, 1);

        assertThatThrownBy(() -> consumer.handle(envelopeJson("no-es-uuid", PRODUCER, 1),
                TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class);

        verify(acknowledgment, never()).acknowledge();
    }

    /** Concrete consumer that records the payloads it is asked to process. */
    private static final class RecordingConsumer extends AbstractConsumer {

        private final List<JsonNode> payloads = new ArrayList<>();
        private final ProcessedEventRepository repo;

        RecordingConsumer(final ObjectMapper pObjectMapper,
                          final ProcessedEventRepository pProcessedEventRepository,
                          final String pExpectedProducer,
                          final int pExpectedEventVersion) {
            super(pObjectMapper, pProcessedEventRepository, pExpectedProducer, pExpectedEventVersion);
            this.repo = pProcessedEventRepository;
        }

        @Override
        protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
            final UUID eventId = UUID.fromString(envelope.eventId());
            if (repo != null && !markProcessed(eventId, topic, envelope.organizationId())) {
                return;
            }
            payloads.add(payload);
        }

        List<JsonNode> payloads() {
            return payloads;
        }
    }
}
