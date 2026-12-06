package ar.edu.utn.frc.tup.p4.administration.consumers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterCatalogService;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterCatalogConsumer")
class ParameterCatalogConsumerTest {
    private static final String TOPIC = "roadmap.events";
    private static final String KEY = "T10_ROADMAP";
    private static final String EVENT_TYPE = "PARAMETER_CATALOG_DECLARED";
    @Mock
    private ParameterCatalogService parameterCatalogService;
    @Mock
    private ProcessedEventRegistry processedEventRegistry;
    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Test
    @DisplayName("delegates a valid snake_case declaration together with its source topic")
    void onCatalogEvent_validEvent_delegatesWithSourceTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        when(processedEventRegistry.shouldProcessPlatformEvent("evt-1", EVENT_TYPE, TOPIC,
                ParameterCatalogConsumer.CONSUMER_NAME)).thenReturn(true);

        // WHEN
        consumer.onCatalogEvent(record(event(1, "[]")));

        // THEN
        verify(parameterCatalogService).receive(any(ParameterCatalogEventDto.class), eq(KEY), eq(TOPIC));
        verify(deadLetterPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("ignores records of the topic that are not catalog declarations")
    void onCatalogEvent_otherEventType_ignoresRecord() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = "{\"event_id\":\"evt-1\",\"event_type\":\"NODE_COMPLETED\",\"event_version\":1,"
                + "\"payload\":{\"note\":\"mentions PARAMETER_CATALOG_DECLARED only as text\"}}";

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verifyNoInteractions(processedEventRegistry, parameterCatalogService, deadLetterPublisher);
    }

    @Test
    @DisplayName("ignores unreadable and empty records: the ingestion consumers dead-letter them")
    void onCatalogEvent_notJsonOrNull_ignoresRecord() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();

        // WHEN
        consumer.onCatalogEvent(record("not-json"));
        consumer.onCatalogEvent(record(null));

        // THEN
        verifyNoInteractions(processedEventRegistry, parameterCatalogService, deadLetterPublisher);
    }

    @Test
    @DisplayName("dead-letters a catalog declaration that is not valid JSON")
    void onCatalogEvent_brokenCatalogJson_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = "{\"event_type\":\"PARAMETER_CATALOG_DECLARED\"";

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "malformed envelope");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters a camelCase envelope: the wire is snake_case only")
    void onCatalogEvent_camelCaseEnvelope_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = "{\"eventId\":\"evt-1\",\"eventType\":\"PARAMETER_CATALOG_DECLARED\",\"eventVersion\":1,"
                + "\"producer\":\"tema-10-roadmap-service\",\"payload\":{\"ownerMicroservice\":\"T10_ROADMAP\","
                + "\"catalogVersion\":1,\"parameters\":[]}}";

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "malformed envelope");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters an envelope without event_version")
    void onCatalogEvent_missingEventVersion_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = "{\"event_id\":\"evt-1\",\"event_type\":\"PARAMETER_CATALOG_DECLARED\","
                + "\"producer\":\"tema-10-roadmap-service\",\"payload\":{\"owner_microservice\":\"T10_ROADMAP\","
                + "\"catalog_version\":1,\"parameters\":[]}}";

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "bad event_version");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters an envelope whose event_version is not 1")
    void onCatalogEvent_eventVersionTwo_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = event(2, "[]");

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "bad event_version");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("discards duplicate event ids before applying the catalog")
    void onCatalogEvent_duplicateEvent_discardsIt() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        when(processedEventRegistry.shouldProcessPlatformEvent("evt-1", EVENT_TYPE, TOPIC,
                ParameterCatalogConsumer.CONSUMER_NAME)).thenReturn(false);

        // WHEN
        consumer.onCatalogEvent(record(event(1, "[]")));

        // THEN
        verify(parameterCatalogService, never()).receive(any(), any(), any());
        verify(deadLetterPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters a catalog larger than 256 KB")
    void onCatalogEvent_oversizedMessage_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = EVENT_TYPE + "x".repeat(256 * 1024);

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "message exceeds 256 KB");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters a catalog with more than 100 entries")
    void onCatalogEvent_tooManyEntries_publishesToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String entries = "[" + "{},".repeat(100) + "{}]";
        String value = event(1, entries);

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "too many entries");
        verify(parameterCatalogService, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("dead-letters a declaration the service rejects, with the service reason")
    void onCatalogEvent_serviceRejectsDeclaration_publishesReasonToDeadLetterTopic() {
        // GIVEN
        ParameterCatalogConsumer consumer = consumer();
        String value = event(1, "[]");
        when(processedEventRegistry.shouldProcessPlatformEvent("evt-1", EVENT_TYPE, TOPIC,
                ParameterCatalogConsumer.CONSUMER_NAME)).thenReturn(true);
        doThrow(new IllegalArgumentException("owner does not match topic"))
                .when(parameterCatalogService).receive(any(), eq(KEY), eq(TOPIC));

        // WHEN
        consumer.onCatalogEvent(record(value));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, KEY, value, "owner does not match topic");
    }

    private ParameterCatalogConsumer consumer() {
        return new ParameterCatalogConsumer(new ObjectMapper(), parameterCatalogService,
                processedEventRegistry, deadLetterPublisher);
    }

    private ConsumerRecord<String, String> record(String value) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, KEY, value);
    }

    private String event(int eventVersion, String parameters) {
        return "{\"event_id\":\"evt-1\",\"event_type\":\"PARAMETER_CATALOG_DECLARED\",\"event_version\":"
                + eventVersion + ",\"timestamp\":\"2026-10-23T12:00:00Z\",\"producer\":\"tema-10-roadmap-service\","
                + "\"payload\":{\"owner_microservice\":\"T10_ROADMAP\",\"catalog_version\":1,\"parameters\":"
                + parameters + "}}";
    }
}
