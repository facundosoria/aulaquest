package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.entities.BounceKind;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MailOutcomeRecorderTest {

    private final MailLogRepository mailLogs = mock(MailLogRepository.class);
    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final ObjectMapper objectMapper = Jackson2ObjectMapperBuilder.json()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();
    private final MailOutcomeRecorder recorder =
            new MailOutcomeRecorder(mailLogs, outbox, objectMapper, new KafkaTopicsProperties());

    @BeforeEach
    void setUp() {
        when(mailLogs.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(outbox.save(any(OutboxEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void sentMailWithCorrelationPublishesOneResultKeyedByCorrelation() throws Exception {
        MailLog log = sentLog();
        log.attachCorrelation("roster-9");

        recorder.save(log);
        recorder.save(log);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox, times(1)).save(captor.capture());
        OutboxEvent event = captor.getValue();
        assertEquals("roster-9", event.getMessageKey());
        assertEquals("notifications.events", event.getDestinationTopic());
        JsonNode body = objectMapper.readTree(event.getPayload());
        assertEquals("MAIL_DELIVERY_RESULT", body.get("event_type").asText());
        assertEquals(1, body.get("event_version").asInt());
        assertEquals("tema-11-social-notifications", body.get("producer").asText());
        assertEquals(log.getEventId().toString(), body.get("payload").get("mail_event_id").asText());
        assertEquals("roster-9", body.get("payload").get("correlation_id").asText());
        assertEquals("a@b.com", body.get("payload").get("recipient").asText());
        assertEquals("2026-10-04T12:00:00Z", body.get("payload").get("occurred_at").asText());
        assertEquals("SENT", body.get("payload").get("status").asText());
        assertTrue(body.get("payload").get("reason").isNull());
        assertTrue(body.get("eventType") == null);
        assertTrue(body.get("payload").get("mailEventId") == null);
        assertTrue(body.get("payload").get("correlationId") == null);
        assertTrue(body.get("payload").get("occurredAt") == null);
    }

    @Test
    void mailWithoutCorrelationIsKeyedByEventIdAndFailedReasonIsTheEnum() throws Exception {
        MailLog log = sentLog();
        log.markFailed(FailureReason.TRANSPORT_PERMANENT, "rejected");

        recorder.save(log);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());
        assertEquals(log.getEventId().toString(), captor.getValue().getMessageKey());
        JsonNode reason = objectMapper.readTree(captor.getValue().getPayload()).get("payload").get("reason");
        assertEquals("TRANSPORT_PERMANENT", reason.asText());
    }

    @Test
    void bounceReasonDistinguishesHardAndSoft() throws Exception {
        MailLog log = sentLog();
        log.markBounced(BounceKind.HARD, "550 user unknown", Instant.parse("2026-10-04T13:00:00Z"));

        recorder.save(log);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertEquals("BOUNCED", payload.get("status").asText());
        assertEquals("HARD: 550 user unknown", payload.get("reason").asText());
    }

    @Test
    void retryingMailDoesNotPublishAResult() {
        MailLog log = sentLog();
        log.markRetrying(FailureReason.TRANSPORT_TRANSIENT, "down");

        recorder.save(log);

        verify(outbox, never()).save(any(OutboxEvent.class));
        assertEquals(MailStatus.RETRYING, log.getStatus());
    }

    @Test
    void theResultCarriesTheOrganizationOfTheMailRequest() throws Exception {
        MailLog log = sentLog();
        log.attachOrganization(Organizations.ORG_A);

        recorder.save(log);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());
        assertEquals(Organizations.ORG_A.toString(),
                objectMapper.readTree(captor.getValue().getPayload()).get("organization_id").asText());
    }

    @Test
    void aRequestWithoutOrganizationYieldsAResultWithoutOrganization() throws Exception {
        recorder.save(sentLog());

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());
        JsonNode organization = objectMapper.readTree(captor.getValue().getPayload()).get("organization_id");
        assertTrue(organization == null || organization.isNull());
    }

    private MailLog sentLog() {
        MailLog log = new MailLog(UUID.randomUUID(), UUID.randomUUID(), "a@b.com", "EMAIL_2FA", "prod", Instant.now());
        log.markSent(Instant.parse("2026-10-04T12:00:00Z"));
        return log;
    }
}
