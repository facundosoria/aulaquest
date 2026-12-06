package com.utn.socialnotifications.notifications.channels.mail.listeners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.ExponentialRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.FixedRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.core.DeliveryOrigin;
import com.utn.socialnotifications.notifications.channels.mail.core.DispatchOutcome;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.retry.MailRetryBackOff;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

class MailRetryListenerTest {

    private final UUID eventId = UUID.randomUUID();
    private final EventEnvelope<MailRequestedPayload> envelope = new EventEnvelope<>(
            eventId, "EMAIL_2FA", 1, Instant.now(), "test-producer",
            new MailRequestedPayload("user@example.com", Map.of()));

    private final ObjectMapper objectMapper = mock(ObjectMapper.class);
    private final MailDispatchService dispatchService = mock(MailDispatchService.class);
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final MailRetryBackOff backOff = new MailRetryBackOff(fastRetryProperties(), new KafkaTopicsProperties());
    private final MailRetryListener listener = new MailRetryListener(
            objectMapper, dispatchService, kafkaTemplate, new KafkaTopicsProperties(), backOff);

    @Test
    void retriesUntilExhaustedThenSendsToDlt() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(retryableOutcome(), retryableOutcome(), retryableOutcome());
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(completedFuture());

        listener.onRetry(record("mail.events.retry.short"), mock(Acknowledgment.class));

        verify(dispatchService, times(3)).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> dltRecord = captor.getValue();
        assertEquals("mail.events.dlt", dltRecord.topic());
        assertEquals("TRANSPORT_TRANSIENT", header(dltRecord, "x-mail-failure-reason"));
        assertEquals("mail down", header(dltRecord, "x-mail-failure-error"));
    }

    @Test
    void succeedsOnLaneWithoutDlt() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(retryableOutcome(), DispatchOutcome.sent());

        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        listener.onRetry(record("mail.events.retry.short"), acknowledgment);

        verify(dispatchService, times(2)).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void resolvesPolicyFromLaneTopic() {
        KafkaTopicsProperties topics = new KafkaTopicsProperties();
        assertEquals(RetryPolicyClass.SHORT, backOff.policyForTopic(topics.getMailEventsRetryShort()));
        assertEquals(RetryPolicyClass.STANDARD, backOff.policyForTopic(topics.getMailEventsRetryStandard()));
        assertEquals(RetryPolicyClass.QUOTA, backOff.policyForTopic(topics.getMailEventsRetryQuota()));
        assertEquals(RetryPolicyClass.SHORT, backOff.policyForTopic("unknown"));
        assertEquals(RetryPolicyClass.SHORT, backOff.policyForTopic(null));
    }

    @Test
    void aTerminalOutcomeGoesToTheDltOnceAndIsAcknowledged() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.terminal(FailureReason.TRANSPORT_PERMANENT, null));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(completedFuture());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onRetry(record("mail.events.retry.standard", tracedHeaders()), acknowledgment);

        verify(dispatchService).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> dltRecord = captor.getValue();
        assertEquals("mail.events.dlt", dltRecord.topic());
        assertEquals("TRANSPORT_PERMANENT", header(dltRecord, "x-mail-failure-reason"));
        assertNull(dltRecord.headers().lastHeader("x-mail-failure-error"));
        assertEquals("keep", header(dltRecord, "x-trace"));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aDuplicateOutcomeIsAcknowledgedWithoutADltRecord() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.duplicate());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onRetry(record("mail.events.retry.quota"), acknowledgment);

        verify(dispatchService).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anOrphanedRetryIsAcknowledgedWithoutADltRecord() throws Exception {
        when(objectMapper.readValue(any(String.class), any(TypeReference.class))).thenReturn(envelope);
        when(dispatchService.dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class)))
                .thenReturn(DispatchOutcome.retryOrphaned());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onRetry(record("mail.events.retry.short"), acknowledgment);

        verify(dispatchService).dispatch(any(EventEnvelope.class), any(DeliveryOrigin.class));
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));
        verify(acknowledgment).acknowledge();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private CompletableFuture completedFuture() {
        return mock(CompletableFuture.class);
    }

    private DispatchOutcome retryableOutcome() {
        return DispatchOutcome.retryable(FailureReason.TRANSPORT_TRANSIENT, RetryPolicyClass.SHORT, "mail down");
    }

    private String header(final ProducerRecord<String, String> record, final String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private ConsumerRecord<String, String> record(final String topic) {
        return record(topic, new RecordHeaders());
    }

    private Headers tracedHeaders() {
        RecordHeaders headers = new RecordHeaders();
        headers.add("x-trace", "keep".getBytes(StandardCharsets.UTF_8));
        return headers;
    }

    private ConsumerRecord<String, String> record(final String topic, final Headers headers) {
        return new ConsumerRecord<>(
                topic,
                0,
                0L,
                Instant.now().toEpochMilli(),
                TimestampType.CREATE_TIME,
                -1,
                -1,
                eventId.toString(),
                "{}",
                headers,
                Optional.empty());
    }

    private MailingProperties fastRetryProperties() {
        ExponentialRetryConfig shortLane = new ExponentialRetryConfig(3, Duration.ofMillis(1), 1.5);
        ExponentialRetryConfig standard = new ExponentialRetryConfig(3, Duration.ofMillis(1), 1.5);
        FixedRetryConfig quota = new FixedRetryConfig(3, Duration.ofMillis(1));
        return new MailingProperties("smtp", "no-reply@test.local", 30, null,
                new RetryProperties(shortLane, standard, quota), Map.of());
    }
}