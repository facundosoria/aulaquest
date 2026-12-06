package com.utn.socialnotifications.notifications.channels.mail.listeners;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.core.DeliveryOrigin;
import com.utn.socialnotifications.notifications.channels.mail.core.DispatchOutcome;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.retry.MailRetryBackOff;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@Profile("kafka")
public class MailRetryListener {

    private static final TypeReference<EventEnvelope<MailRequestedPayload>> TYPE = new TypeReference<>() { };

    private final ObjectMapper objectMapper;
    private final MailDispatchService dispatchService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final KafkaTopicsProperties topics;
    private final MailRetryBackOff backOff;

    public MailRetryListener(final ObjectMapper mapper, final MailDispatchService service,
                             final KafkaTemplate<String, String> template, final KafkaTopicsProperties topicProperties,
                             final MailRetryBackOff retryBackOff) {
        this.objectMapper = mapper;
        this.dispatchService = service;
        this.kafkaTemplate = template;
        this.topics = topicProperties;
        this.backOff = retryBackOff;
    }

    @KafkaListener(topics = {
            "${app.kafka.topics.mail-events-retry-short}",
            "${app.kafka.topics.mail-events-retry-standard}",
            "${app.kafka.topics.mail-events-retry-quota}"
    }, groupId = MailEventConsumer.GROUP_ID)
    public void onRetry(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment)
            throws ExecutionException, InterruptedException, JsonProcessingException {
        EventEnvelope<MailRequestedPayload> envelope = objectMapper.readValue(record.value(), TYPE);
        DispatchOutcome outcome = dispatch(record, envelope);
        if (outcome.type() == DispatchOutcome.Type.RETRYABLE || outcome.type() == DispatchOutcome.Type.TERMINAL) {
            sendToDlt(record, outcome);
        }
        acknowledgment.acknowledge();
    }

    private DispatchOutcome dispatch(final ConsumerRecord<String, String> record,
                                     final EventEnvelope<MailRequestedPayload> envelope) {
        RetryPolicyClass policy = backOff.policyForTopic(record.topic());
        try {
            return backOff.templateFor(policy).execute(context -> {
                DispatchOutcome current = dispatchService.dispatch(envelope, DeliveryOrigin.RETRY_TOPIC);
                if (current.type() == DispatchOutcome.Type.RETRYABLE) {
                    throw new RetryableOutcome(current);
                }
                return current;
            });
        } catch (RetryableOutcome exception) {
            return exception.outcome();
        }
    }

    private static final class RetryableOutcome extends RuntimeException {

        private final DispatchOutcome outcome;

        private RetryableOutcome(final DispatchOutcome current) {
            this.outcome = current;
        }

        private DispatchOutcome outcome() {
            return outcome;
        }
    }

    private void sendToDlt(final ConsumerRecord<String, String> record, final DispatchOutcome outcome)
            throws ExecutionException, InterruptedException {
        RecordHeaders headers = new RecordHeaders();
        record.headers().forEach(headers::add);
        headers.add("x-mail-failure-reason", outcome.reason().name().getBytes(StandardCharsets.UTF_8));
        if (outcome.error() != null) {
            headers.add("x-mail-failure-error", outcome.error().getBytes(StandardCharsets.UTF_8));
        }
        kafkaTemplate.send(new ProducerRecord<>(topics.getMailEventsDlt(), null, record.key(), record.value(), headers))
                .get();
    }
}
