package com.utn.socialnotifications.notifications.channels.mail.listeners;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.mail.core.MailDispatchService;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@Profile("kafka")
public class MailDeadLetterListener {

    private static final TypeReference<EventEnvelope<MailRequestedPayload>> TYPE = new TypeReference<>() { };
    private static final String REASON_HEADER = "x-mail-failure-reason";
    private static final String ERROR_HEADER = "x-mail-failure-error";
    private final ObjectMapper objectMapper;
    private final MailDispatchService dispatchService;

    public MailDeadLetterListener(final ObjectMapper mapper, final MailDispatchService service) {
        this.objectMapper = mapper;
        this.dispatchService = service;
    }

    @KafkaListener(topics = "${app.kafka.topics.mail-events-dlt}", groupId = MailEventConsumer.GROUP_ID)
    public void onDlt(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment)
            throws JsonProcessingException {
        EventEnvelope<MailRequestedPayload> envelope = objectMapper.readValue(record.value(), TYPE);
        if (envelope.eventId() != null) {
            FailureReason reason = readReason(record);
            String error = readError(record);
            dispatchService.markFailed(envelope.eventId(), reason, error);
        }
        acknowledgment.acknowledge();
    }

    private FailureReason readReason(final ConsumerRecord<String, String> record) {
        if (record.headers().lastHeader(REASON_HEADER) == null) {
            return FailureReason.TRANSPORT_TRANSIENT;
        }
        String value = new String(record.headers().lastHeader(REASON_HEADER).value(), StandardCharsets.UTF_8);
        try {
            return FailureReason.valueOf(value);
        } catch (IllegalArgumentException exception) {
            return FailureReason.TRANSPORT_TRANSIENT;
        }
    }

    private String readError(final ConsumerRecord<String, String> record) {
        if (record.headers().lastHeader(ERROR_HEADER) == null) {
            return "Sent to DLT";
        }
        return "Sent to DLT: " + new String(record.headers().lastHeader(ERROR_HEADER).value(), StandardCharsets.UTF_8);
    }
}
