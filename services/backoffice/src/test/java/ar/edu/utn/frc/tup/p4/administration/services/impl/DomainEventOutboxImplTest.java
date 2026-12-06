package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the generic outbox writer (S3). Every injected dependency is
 * mocked, including the ObjectMapper: the envelope is checked by capturing
 * the structure handed to the serializer.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for DomainEventOutboxImpl")
class DomainEventOutboxImplTest {

    /** Serialized envelope returned by the mocked mapper. */
    private static final String SERIALIZED_ENVELOPE = "{\"envelope\":true}";

    /** Mocked outbox repository. */
    @Mock
    private OutboxMessageRepository outboxMessageRepository;

    /** Mocked JSON mapper. */
    @Mock
    private ObjectMapper objectMapper;

    /** Writer under test. */
    @InjectMocks
    private DomainEventOutboxImpl domainEventOutbox;

    /** Leaves the logging context clean for the next test. */
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("A valid event is stored as a PENDING row keyed by its partition key")
    void append_withValidEvent_savesPendingRowWithPartitionKeyAsMessageKey() throws JsonProcessingException {
        // GIVEN
        OutboxEventRequestDto event = validEvent();
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(event);

        // THEN
        OutboxMessage saved = captureSavedMessage();
        assertEquals("StudentRisk", saved.getAggregateType());
        assertEquals(event.getAggregateId(), saved.getAggregateId());
        assertEquals("cohort-2w2", saved.getParamKey());
        assertEquals("STUDENT_AT_HIGH_RISK", saved.getEventType());
        assertEquals(SERIALIZED_ENVELOPE, saved.getPayload());
        assertEquals(OutboxStatus.PENDING, saved.getStatus());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    @DisplayName("The payload is wrapped in the six-field platform envelope")
    void append_withValidEvent_wrapsPayloadInSixFieldEnvelope() throws JsonProcessingException {
        // GIVEN
        OutboxEventRequestDto event = validEvent();
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(event);

        // THEN
        Map<String, Object> envelope = captureSerializedEnvelope();
        assertEquals(List.of("event_id", "event_type", "event_version", "timestamp", "producer", "payload"),
                List.copyOf(envelope.keySet()));
        assertNotNull(UUID.fromString((String) envelope.get("event_id")));
        assertEquals("STUDENT_AT_HIGH_RISK", envelope.get("event_type"));
        assertEquals(DomainEventOutboxImpl.EVENT_VERSION, envelope.get("event_version"));
        assertNotNull(Instant.parse((String) envelope.get("timestamp")));
        assertEquals("tema-12-backoffice-service", envelope.get("producer"));
        assertSame(event.getPayload(), envelope.get("payload"));
    }

    @Test
    @DisplayName("The trace left in the MDC by the Gateway filter is stored with the row")
    void append_withTraceInMdc_copiesRequestIdAndTraceparent() throws JsonProcessingException {
        // GIVEN
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, traceparent);
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(validEvent());

        // THEN
        OutboxMessage saved = captureSavedMessage();
        assertEquals("req-123", saved.getRequestId());
        assertEquals(traceparent, saved.getTraceparent());
    }

    @Test
    @DisplayName("Outside an HTTP request the trace columns stay null")
    void append_withoutTraceInMdc_leavesTraceNull() throws JsonProcessingException {
        // GIVEN
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(validEvent());

        // THEN
        OutboxMessage saved = captureSavedMessage();
        assertNull(saved.getRequestId());
        assertNull(saved.getTraceparent());
    }

    @Test
    @DisplayName("The destination topic of the event is stored with the row")
    void append_withTopic_storesRowTopic() throws JsonProcessingException {
        // GIVEN
        OutboxEventRequestDto event = validEvent();
        event.setTopic("custom.routed.topic");
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(event);

        // THEN
        assertEquals("custom.routed.topic", captureSavedMessage().getTopic());
    }

    @Test
    @DisplayName("A blank topic is stored as null so the default topic is used")
    void append_withBlankTopic_storesNullTopic() throws JsonProcessingException {
        // GIVEN
        OutboxEventRequestDto event = validEvent();
        event.setTopic("  ");
        when(objectMapper.writeValueAsString(any())).thenReturn(SERIALIZED_ENVELOPE);

        // WHEN
        domainEventOutbox.append(event);

        // THEN
        assertNull(captureSavedMessage().getTopic());
    }

    @Test
    @DisplayName("A null event is rejected and nothing is stored")
    void append_withNullEvent_throwsIllegalArgumentException() {
        // GIVEN / WHEN
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> domainEventOutbox.append(null));

        // THEN
        assertEquals("The outbox event must not be null", exception.getMessage());
        verify(outboxMessageRepository, never()).save(any());
    }

    /**
     * Events with one mandatory field missing, blank or made of spaces.
     * @return the invalid events and the name of the offending field
     */
    static Stream<Arguments> eventsWithMissingField() {
        return Stream.of(
                Arguments.of(withAggregateType(null), "aggregateType"),
                Arguments.of(withAggregateType("  "), "aggregateType"),
                Arguments.of(withAggregateId(""), "aggregateId"),
                Arguments.of(withPartitionKey(null), "partitionKey"),
                Arguments.of(withPartitionKey(" "), "partitionKey"),
                Arguments.of(withEventType(""), "eventType"));
    }

    @ParameterizedTest(name = "missing {1}")
    @MethodSource("eventsWithMissingField")
    @DisplayName("An event without a mandatory field is rejected and nothing is stored")
    void append_withMissingMandatoryField_throwsIllegalArgumentException(
            OutboxEventRequestDto event, String field) {
        // GIVEN / WHEN
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> domainEventOutbox.append(event));

        // THEN
        assertTrue(exception.getMessage().contains(field));
        verify(outboxMessageRepository, never()).save(any());
    }

    @Test
    @DisplayName("An event without payload is rejected and nothing is stored")
    void append_withNullPayload_throwsIllegalArgumentException() {
        // GIVEN
        OutboxEventRequestDto event = validEvent();
        event.setPayload(null);

        // WHEN
        IllegalArgumentException exception =
                assertThrows(IllegalArgumentException.class, () -> domainEventOutbox.append(event));

        // THEN
        assertEquals("The outbox event payload must not be null", exception.getMessage());
        verify(outboxMessageRepository, never()).save(any());
    }

    @Test
    @DisplayName("A serialization failure aborts the write with IllegalStateException")
    void append_whenSerializationFails_throwsIllegalStateException() throws JsonProcessingException {
        // GIVEN
        JsonProcessingException failure = new JsonProcessingException("boom") { };
        when(objectMapper.writeValueAsString(any())).thenThrow(failure);

        // WHEN
        IllegalStateException exception =
                assertThrows(IllegalStateException.class, () -> domainEventOutbox.append(validEvent()));

        // THEN
        assertEquals("The STUDENT_AT_HIGH_RISK event could not be serialized", exception.getMessage());
        assertSame(failure, exception.getCause());
        verify(outboxMessageRepository, never()).save(any());
    }

    /**
     * Captures the row handed to the repository.
     * @return the saved row
     */
    private OutboxMessage captureSavedMessage() {
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);
        verify(outboxMessageRepository).save(captor.capture());
        return captor.getValue();
    }

    /**
     * Captures the envelope handed to the JSON mapper.
     * @return the envelope structure
     * @throws JsonProcessingException never, required by the mocked signature
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> captureSerializedEnvelope() throws JsonProcessingException {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(objectMapper).writeValueAsString(captor.capture());
        return (Map<String, Object>) captor.getValue();
    }

    /**
     * Builds a complete event, as reporting would emit for a student at risk.
     * @return a valid event
     */
    private static OutboxEventRequestDto validEvent() {
        return OutboxEventRequestDto.builder()
                .aggregateType("StudentRisk")
                .aggregateId(UUID.randomUUID().toString())
                .partitionKey("cohort-2w2")
                .eventType("STUDENT_AT_HIGH_RISK")
                .payload(Map.of("cohortId", "cohort-2w2", "riskLevel", "HIGH"))
                .build();
    }

    /**
     * Valid event with a different aggregate type.
     * @param value aggregate type to set
     * @return the event
     */
    private static OutboxEventRequestDto withAggregateType(String value) {
        OutboxEventRequestDto event = validEvent();
        event.setAggregateType(value);
        return event;
    }

    /**
     * Valid event with a different aggregate id.
     * @param value aggregate id to set
     * @return the event
     */
    private static OutboxEventRequestDto withAggregateId(String value) {
        OutboxEventRequestDto event = validEvent();
        event.setAggregateId(value);
        return event;
    }

    /**
     * Valid event with a different partition key.
     * @param value partition key to set
     * @return the event
     */
    private static OutboxEventRequestDto withPartitionKey(String value) {
        OutboxEventRequestDto event = validEvent();
        event.setPartitionKey(value);
        return event;
    }

    /**
     * Valid event with a different event type.
     * @param value event type to set
     * @return the event
     */
    private static OutboxEventRequestDto withEventType(String value) {
        OutboxEventRequestDto event = validEvent();
        event.setEventType(value);
        return event;
    }
}
