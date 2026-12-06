package com.utn.socialnotifications.notifications.channels.mail.listeners;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.event.EventMdc;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.core.DeliveryOrigin;
import com.utn.socialnotifications.notifications.channels.mail.core.DispatchOutcome;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@Profile("kafka")
public class MailEventConsumer {

    public static final String GROUP_ID = "social-notifications-service-mail";
    private static final Logger LOGGER = LoggerFactory.getLogger(MailEventConsumer.class);
    private static final TypeReference<EventEnvelope<MailRequestedPayload>> TYPE = new TypeReference<>() { };

    private final ObjectMapper objectMapper;
    private final MailDispatchService dispatchService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final KafkaTopicsProperties topics;

    public MailEventConsumer(final ObjectMapper mapper, final MailDispatchService service,
                             final KafkaTemplate<String, String> template, final KafkaTopicsProperties topicProperties) {
        this.objectMapper = mapper;
        this.dispatchService = service;
        this.kafkaTemplate = template;
        this.topics = topicProperties;
    }

    @KafkaListener(topics = "${app.kafka.topics.system-notifications}", groupId = GROUP_ID)
    public void onMailEvent(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment)
            throws ExecutionException, InterruptedException {
        EventEnvelope<MailRequestedPayload> envelope = read(record.value());
        if (isSharedNotificationsTopic(record.topic()) && !isEmailEvent(envelope)) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope == null || envelope.eventId() == null) {
            send(topics.getMailEventsDlt(), record.key(), record.value());
            acknowledgment.acknowledge();
            return;
        }
        EventMdc.put(envelope.eventId().toString(), envelope.producer(), envelope.eventType(), traceparent(record));
        try {
            DispatchOutcome outcome = dispatchService.dispatch(envelope, DeliveryOrigin.MAIN_TOPIC);
            handle(record, envelope, outcome);
            acknowledgment.acknowledge();
            LOGGER.info("Mail event {} -> {}", envelope.eventId(), outcome.type());
        } finally {
            EventMdc.clear();
        }
    }

    /**
     * Returns whether the record came from the shared notifications topic.
     *
     * @param topic consumed topic.
     * @return true for {@code notifications.events}.
     */
    private boolean isSharedNotificationsTopic(final String topic) {
        return topics.getSystemNotifications().equals(topic);
    }

    /**
     * Returns whether the envelope is a transactional email request.
     *
     * @param envelope parsed envelope, possibly null.
     * @return true when {@code eventType} starts with {@code EMAIL_}.
     */
    private static boolean isEmailEvent(final EventEnvelope<MailRequestedPayload> envelope) {
        return envelope != null
                && envelope.eventType() != null
                && envelope.eventType().startsWith("EMAIL_");
    }

    private EventEnvelope<MailRequestedPayload> read(final String value) {
        try {
            return objectMapper.readValue(value, TYPE);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("Malformed mail event sent to DLT");
            return null;
        }
    }

    private void handle(final ConsumerRecord<String, String> record, final EventEnvelope<MailRequestedPayload> envelope,
                        final DispatchOutcome outcome) throws ExecutionException, InterruptedException {
        if (outcome.type() == DispatchOutcome.Type.RETRYABLE) {
            String topic = retryTopic(outcome.retryPolicy());
            send(topic, record.key(), record.value());
            dispatchService.confirmRetryHandoff(envelope.eventId(), outcome.reason(), outcome.error());
        } else if (outcome.type() == DispatchOutcome.Type.TERMINAL) {
            send(topics.getMailEventsDlt(), record.key(), record.value());
        }
    }

    private String retryTopic(final RetryPolicyClass retryPolicy) {
        return switch (retryPolicy) {
            case SHORT -> topics.getMailEventsRetryShort();
            case STANDARD -> topics.getMailEventsRetryStandard();
            case QUOTA -> topics.getMailEventsRetryQuota();
        };
    }

    private void send(final String topic, final String key, final String value) throws ExecutionException, InterruptedException {
        kafkaTemplate.send(topic, key, value).get();
    }

    private String traceparent(final ConsumerRecord<String, String> record) {
        if (record.headers().lastHeader("traceparent") == null) {
            return null;
        }
        return new String(record.headers().lastHeader("traceparent").value());
    }
}
