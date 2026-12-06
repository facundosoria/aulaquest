package com.utn.socialnotifications.chat.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

class ChatOutboxRelayTest {

    @AfterEach
    void clearTrace() {
        MDC.remove("traceparent");
    }

    @Test
    void marksPublishedWhenKafkaAcknowledgesTheRow() {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));

        new ChatOutboxRelay(claimer, repository, template, 5, 3000, 5000).publishDue();

        assertEquals(ChatOutboxStatus.PUBLISHED, event.getStatus());
        assertNotNull(event.getPublishedAt());
        assertEquals(0, event.getAttempts());
        verify(repository).save(event);
    }

    @Test
    void recordsBackoffWhenKafkaFailsAndAttemptsRemain() {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        new ChatOutboxRelay(claimer, repository, template, 2, 3000, 5000).publishDue();

        assertEquals(ChatOutboxStatus.PENDING, event.getStatus());
        assertEquals(1, event.getAttempts());
        assertEquals("broker down", event.getLastError());
        assertTrue(event.getNextAttemptAt().isAfter(Instant.now()));
        verify(repository).save(event);
    }

    @Test
    void marksFailedWhenTheRetryBudgetIsExhausted() {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        new ChatOutboxRelay(claimer, repository, template, 1, 3000, 5000).publishDue();

        assertEquals(ChatOutboxStatus.FAILED, event.getStatus());
        assertEquals(1, event.getAttempts());
        assertEquals("broker down", event.getLastError());
        assertEquals("{\"event_id\":\"same\"}", event.getPayload());
        assertNotNull(event.getNextAttemptAt());
        assertNull(event.getPublishedAt());
        verify(repository).save(event);
    }

    @Test
    void marksFailureWhenTheSendTimesOutAndKeepsTheBatchGoing() {
        ChatOutboxEvent slow = event();
        ChatOutboxEvent fast = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(slow, fast);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        CompletableFuture<SendResult<String, String>> stalled =
                new CompletableFuture<SendResult<String, String>>()
                        .completeOnTimeout(null, 1000, TimeUnit.MILLISECONDS);
        when(template.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            if (slow.getAggregateId().toString().equals(record.key())) {
                return stalled;
            }
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });

        new ChatOutboxRelay(claimer, repository, template, 10, 3000, 100).publishDue();

        assertEquals(ChatOutboxStatus.PENDING, slow.getStatus());
        assertEquals(1, slow.getAttempts());
        assertTrue(slow.getNextAttemptAt().isAfter(Instant.now()));
        assertEquals(ChatOutboxStatus.PUBLISHED, fast.getStatus());
        verify(repository).save(slow);
        verify(repository).save(fast);
    }

    @Test
    void keepsProcessingTheBatchWhenOneSendThrows() {
        ChatOutboxEvent failing = event();
        ChatOutboxEvent healthy = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(failing, healthy);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        when(template.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            if (failing.getAggregateId().toString().equals(record.key())) {
                throw new IllegalStateException("producer exploded");
            }
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });

        new ChatOutboxRelay(claimer, repository, template, 10, 3000, 5000).publishDue();

        assertEquals(ChatOutboxStatus.PENDING, failing.getStatus());
        assertEquals(1, failing.getAttempts());
        assertEquals("producer exploded", failing.getLastError());
        assertEquals(ChatOutboxStatus.PUBLISHED, healthy.getStatus());
        verify(repository).save(failing);
        verify(repository).save(healthy);
    }

    @Test
    void savesFailureBeforeRestoringInterruptFlagSoHikariCanGetConnection() throws Exception {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        when(template.send(any(ProducerRecord.class))).thenReturn(future);

        // Captures whether the interrupt flag is set at the moment repository.save() is called.
        // The flag must NOT be active yet: HikariCP checks it before obtaining a connection.
        boolean[] interruptedDuringSave = {false};
        org.mockito.Mockito.doAnswer(inv -> {
            interruptedDuringSave[0] = Thread.currentThread().isInterrupted();
            return null;
        }).when(repository).save(any());

        Thread runner = new Thread(() ->
                new ChatOutboxRelay(claimer, repository, template, 5, 3000, 5000).publishDue());
        runner.start();
        Thread.sleep(50);
        runner.interrupt();
        runner.join(2000);

        verify(repository).save(event);
        assertEquals(ChatOutboxStatus.PENDING, event.getStatus());
        assertEquals(1, event.getAttempts());
        assertFalse(interruptedDuringSave[0],
                "interrupt flag must not be set during repository.save() so HikariCP can acquire a connection");
    }

    @Test
    void publishesOnlyWhatTheClaimerHandedOver() {
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning();
        KafkaTemplate<String, String> template = mockKafkaTemplate();

        new ChatOutboxRelay(claimer, repository, template, 10, 3000, 5000).publishDue();

        verify(claimer).claimDue();
    }

    @Test
    void sendsTheFourContractHeadersAndKeepsTheMdcTraceparent() {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(template.send(captor.capture()))
                .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));
        final String trace = "00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-01";
        MDC.put("traceparent", trace);

        new ChatOutboxRelay(claimer, repository, template, 5, 3000, 5000).publishDue();

        ProducerRecord<String, String> record = captor.getValue();
        assertEquals(event.getEventId().toString(), header(record, "eventId"));
        assertEquals(event.getEventType(), header(record, "eventType"));
        assertEquals(event.getEventId().toString(), header(record, "X-Request-Id"));
        assertEquals(trace, header(record, "traceparent"));
    }

    @Test
    void opensATraceWhenTheMdcHasNone() {
        ChatOutboxEvent event = event();
        ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        ChatOutboxClaimer claimer = claimerReturning(event);
        KafkaTemplate<String, String> template = mockKafkaTemplate();
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(template.send(captor.capture()))
                .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));

        new ChatOutboxRelay(claimer, repository, template, 5, 3000, 5000).publishDue();

        String traceparent = header(captor.getValue(), "traceparent");
        assertTrue(traceparent.startsWith("00-"));
        assertEquals(55, traceparent.length());
    }

    private static String header(final ProducerRecord<String, String> record, final String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static ChatOutboxClaimer claimerReturning(final ChatOutboxEvent... events) {
        ChatOutboxClaimer claimer = mock(ChatOutboxClaimer.class);
        when(claimer.claimDue()).thenReturn(List.of(events));
        return claimer;
    }

    private static ChatOutboxEvent event() {
        return new ChatOutboxEvent(
                UUID.randomUUID(),
                "CHAT_MESSAGE_SENT",
                "chat_message",
                UUID.randomUUID(),
                "chat.events",
                "{\"event_id\":\"same\"}",
                Instant.now()
        );
    }

    @SuppressWarnings("unchecked")
    private static KafkaTemplate<String, String> mockKafkaTemplate() {
        return mock(KafkaTemplate.class);
    }
}
