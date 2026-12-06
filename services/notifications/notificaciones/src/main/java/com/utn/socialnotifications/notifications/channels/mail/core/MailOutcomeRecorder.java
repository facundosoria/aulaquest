package com.utn.socialnotifications.notifications.channels.mail.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailDeliveryResultPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MailOutcomeRecorder {

    static final String EVENT_TYPE = "MAIL_DELIVERY_RESULT";
    static final String PRODUCER = "tema-11-social-notifications";
    private static final String AGGREGATE_TYPE = "mail_log";

    private final MailLogRepository mailLogs;
    private final OutboxEventRepository outboxEvents;
    private final ObjectMapper objectMapper;
    private final KafkaTopicsProperties topics;

    public MailOutcomeRecorder(final MailLogRepository mailLogRepository, final OutboxEventRepository outboxRepository,
                               final ObjectMapper mapper, final KafkaTopicsProperties topicProperties) {
        this.mailLogs = mailLogRepository;
        this.outboxEvents = outboxRepository;
        this.objectMapper = mapper;
        this.topics = topicProperties;
    }

    @Transactional
    public void save(final MailLog log) {
        if (log.claimResultPublication()) {
            outboxEvents.save(toOutbox(log));
        }
        mailLogs.save(log);
    }

    private OutboxEvent toOutbox(final MailLog log) {
        MailDeliveryResultPayload payload = new MailDeliveryResultPayload(
                log.getEventId(), blankToNull(log.getCorrelationId()), log.getRecipient(), occurredAt(log),
                log.getStatus().name(), reason(log));
        EventEnvelope<MailDeliveryResultPayload> envelope = EventEnvelope.create(EVENT_TYPE, PRODUCER,
                log.getOrganizationId(), payload);
        OutboxEvent event = new OutboxEvent(
                envelope.eventId(),
                EVENT_TYPE,
                AGGREGATE_TYPE,
                log.getEventId(),
                topics.getSystemNotifications(),
                serialize(envelope),
                Instant.now());
        event.assignMessageKey(messageKey(log));
        return event;
    }

    private String serialize(final EventEnvelope<MailDeliveryResultPayload> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize mail delivery result", exception);
        }
    }

    private static String messageKey(final MailLog log) {
        if (log.getCorrelationId() == null || log.getCorrelationId().isBlank()) {
            return log.getEventId().toString();
        }
        return log.getCorrelationId();
    }

    private static String reason(final MailLog log) {
        if (log.getStatus() == MailStatus.FAILED && log.getFailureReason() != null) {
            return log.getFailureReason().name();
        }
        if (log.getStatus() == MailStatus.BOUNCED && log.getBounceKind() != null) {
            return log.getBounceKind().name() + ": " + log.getBounceReason();
        }
        return null;
    }

    private static Instant occurredAt(final MailLog log) {
        if (log.getStatus() == MailStatus.SENT && log.getSentAt() != null) {
            return log.getSentAt();
        }
        if (log.getStatus() == MailStatus.BOUNCED && log.getBouncedAt() != null) {
            return log.getBouncedAt();
        }
        return Instant.now();
    }

    private static String blankToNull(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }
}
