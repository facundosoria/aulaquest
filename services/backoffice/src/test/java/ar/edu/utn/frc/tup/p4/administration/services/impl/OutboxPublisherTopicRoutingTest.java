package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.configs.OutboxPublisherProperties;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the per-row topic routing of the outbox publisher (S3, H10).
 * A row with its own topic is published there and, once it exhausts its
 * retries, to "{topic}.DLT"; a row without topic keeps the default topics.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Unit tests for the outbox publisher topic routing")
class OutboxPublisherTopicRoutingTest {

    /** Default topic of the administration events. */
    private static final String DEFAULT_TOPIC = "administration.events";

    /** Default Dead Letter Topic of the administration events. */
    private static final String DEFAULT_DLT = "administration.events.DLT";

    /** Any topic other than the default one, as assigned by T11. */
    private static final String NOTIFICATIONS_TOPIC = "custom.routed.topic";

    /** Mocked outbox repository. */
    @Mock
    private OutboxMessageRepository outboxMessageRepository;

    /** Mocked Kafka client. */
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    /** Mocked publisher settings. */
    @Mock
    private OutboxPublisherProperties outboxPublisherProperties;

    /** Mocked clock: the batch never reaches the end of its lock. */
    @Mock
    private Clock clock;

    /** Publisher under test. */
    @InjectMocks
    private OutboxPublisherServiceImpl outboxPublisherService;

    /** Publisher settings shared by every test. */
    @BeforeEach
    void configurePublisher() {
        when(outboxPublisherProperties.getTopic()).thenReturn(DEFAULT_TOPIC);
        when(outboxPublisherProperties.getDltTopic()).thenReturn(DEFAULT_DLT);
        when(outboxPublisherProperties.getBatchSize()).thenReturn(10);
        when(outboxPublisherProperties.getSendTimeoutMs()).thenReturn(1000L);
        when(outboxPublisherProperties.getMaxRetries()).thenReturn(1);
        when(outboxPublisherProperties.getBackoffBaseMs()).thenReturn(10L);
        when(outboxPublisherProperties.getBackoffMaxMs()).thenReturn(100L);
        when(clock.instant()).thenReturn(Instant.parse("2026-10-31T12:00:00Z"));
    }

    @Test
    @DisplayName("A row with its own topic is published to that topic")
    void publishPendingMessages_withRowTopic_publishesToRowTopic() {
        // GIVEN
        OutboxMessage row = pendingRow(NOTIFICATIONS_TOPIC);
        givenPendingRows(row);
        givenBrokerAccepts();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        ProducerRecord<String, String> sent = captureSentRecords(1).get(0);
        assertEquals(NOTIFICATIONS_TOPIC, sent.topic());
        assertEquals(row.getParamKey(), sent.key());
        assertEquals(OutboxStatus.PUBLISHED, row.getStatus());
    }

    @Test
    @DisplayName("A row without topic keeps the default administration topic")
    void publishPendingMessages_withoutRowTopic_publishesToDefaultTopic() {
        // GIVEN
        givenPendingRows(pendingRow(null));
        givenBrokerAccepts();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertEquals(DEFAULT_TOPIC, captureSentRecords(1).get(0).topic());
    }

    @Test
    @DisplayName("A row with a blank topic falls back to the default topic")
    void publishPendingMessages_withBlankRowTopic_publishesToDefaultTopic() {
        // GIVEN
        givenPendingRows(pendingRow("   "));
        givenBrokerAccepts();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertEquals(DEFAULT_TOPIC, captureSentRecords(1).get(0).topic());
    }

    @Test
    @DisplayName("A routed row that exhausts its retries goes to its own DLT")
    void publishPendingMessages_routedRowExhaustsRetries_forwardsToRowTopicDlt() {
        // GIVEN
        OutboxMessage row = pendingRow(NOTIFICATIONS_TOPIC);
        givenPendingRows(row);
        givenBrokerRejectsFirstThenAccepts();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ProducerRecord<String, String>> sent = captureSentRecords(2);
        assertEquals(NOTIFICATIONS_TOPIC, sent.get(0).topic());
        assertEquals("custom.routed.topic.DLT", sent.get(1).topic());
        assertEquals(OutboxStatus.DEAD_LETTER, row.getStatus());
    }

    @Test
    @DisplayName("A default row that exhausts its retries goes to the configured DLT")
    void publishPendingMessages_defaultRowExhaustsRetries_forwardsToConfiguredDlt() {
        // GIVEN
        OutboxMessage row = pendingRow(null);
        givenPendingRows(row);
        givenBrokerRejectsFirstThenAccepts();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ProducerRecord<String, String>> sent = captureSentRecords(2);
        assertEquals(DEFAULT_TOPIC, sent.get(0).topic());
        assertEquals(DEFAULT_DLT, sent.get(1).topic());
        assertEquals(OutboxStatus.DEAD_LETTER, row.getStatus());
    }

    /**
     * Makes the repository return the given pending rows.
     * @param rows rows ready to publish
     */
    private void givenPendingRows(OutboxMessage... rows) {
        when(outboxMessageRepository.findReadyToPublish(any(), any(), any())).thenReturn(List.of(rows));
    }

    /** Makes every send succeed. */
    private void givenBrokerAccepts() {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(accepted());
    }

    /** Makes the first send fail and the next ones succeed. */
    private void givenBrokerRejectsFirstThenAccepts() {
        CompletableFuture<SendResult<String, String>> rejected =
                CompletableFuture.failedFuture(new IllegalStateException("broker down"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(rejected, accepted());
    }

    /**
     * Completed send future, as returned by a broker acknowledgement.
     * @return the completed future
     */
    private static CompletableFuture<SendResult<String, String>> accepted() {
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Captures the records sent to Kafka.
     * @param expected number of sends expected
     * @return the sent records, in order
     */
    @SuppressWarnings("unchecked")
    private List<ProducerRecord<String, String>> captureSentRecords(int expected) {
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(expected)).send(captor.capture());
        return captor.getAllValues();
    }

    /**
     * Pending row that has never been retried.
     * @param topic destination topic of the row, possibly null
     * @return the row
     */
    private static OutboxMessage pendingRow(String topic) {
        OutboxMessage row = new OutboxMessage();
        row.setId(UUID.randomUUID());
        row.setAggregateType("StudentRisk");
        row.setAggregateId("model-1");
        row.setParamKey("cohort-2w2");
        row.setEventType("STUDENT_AT_HIGH_RISK");
        row.setPayload("{\"eventType\":\"STUDENT_AT_HIGH_RISK\"}");
        row.setStatus(OutboxStatus.PENDING);
        row.setCreatedAt(OffsetDateTime.now());
        row.setTopic(topic);
        return row;
    }
}
