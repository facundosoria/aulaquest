package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Interruption stops the entire tenant sweep; ordinary delivery failures retain retry behavior. */
@ExtendWith(MockitoExtension.class)
class OutboxPollerInterruptionTest {

    private static final UUID FIRST = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final UUID SECOND = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @Mock
    private KafkaTemplate<Object, Object> kafka;

    @Mock
    private OutboxClaimService claims;

    @Mock
    private OutboxOrganizations organizations;

    @Mock
    private OutboxMetrics metrics;

    @Mock
    private CompletableFuture<SendResult<Object, Object>> delivery;

    @AfterEach
    void clearInterruptionAndCheckContext() {
        Thread.interrupted();
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void interruptionStopsRemainingEventsAndDoesNotClaimTheNextOrganization() throws Exception {
        when(organizations.pending()).thenReturn(List.of(FIRST, SECOND));
        when(claims.claimBatch(FIRST)).thenReturn(List.of(event(FIRST), event(FIRST)));
        when(kafka.send(ArgumentMatchers.<ProducerRecord<Object, Object>>any())).thenReturn(delivery);
        when(delivery.get(anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new InterruptedException("stopping"));

        poller().publishPending();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        verify(kafka, times(1)).send(ArgumentMatchers.<ProducerRecord<Object, Object>>any());
        verify(claims, never()).claimBatch(SECOND);
        verify(claims, never()).markFailed(any(), anyString());
        verify(claims, never()).markPublished(any(), anyString());
    }

    @Test
    void anAlreadyInterruptedThreadDoesNotStartAnotherSweep() {
        Thread.currentThread().interrupt();

        poller().publishPending();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        verifyNoInteractions(organizations, claims, kafka, metrics);
    }

    @Test
    void aNormalDeliveryFailureDoesNotStopTheNextOrganization() throws Exception {
        when(organizations.pending()).thenReturn(List.of(FIRST, SECOND));
        when(claims.claimBatch(FIRST)).thenReturn(List.of(event(FIRST)));
        when(claims.claimBatch(SECOND)).thenReturn(List.of(event(SECOND)));
        when(kafka.send(ArgumentMatchers.<ProducerRecord<Object, Object>>any())).thenReturn(delivery);
        when(delivery.get(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new ExecutionException(new IllegalStateException("broker unavailable")));
        when(claims.markFailed(any(), anyString())).thenReturn(new OutboxClaimService.DeliveryResult(true, false, 1));

        poller().publishPending();

        assertThat(Thread.currentThread().isInterrupted()).isFalse();
        verify(claims).claimBatch(SECOND);
        verify(kafka, times(2)).send(ArgumentMatchers.<ProducerRecord<Object, Object>>any());
        verify(claims, times(2)).markFailed(any(), anyString());
    }

    private OutboxPoller poller() {
        OutboxProperties properties = new OutboxProperties(3000L, 5, 50, Duration.ofSeconds(10),
                Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(10));
        OutboxDeliveryProperties deliveryProperties = new OutboxDeliveryProperties(
                Duration.ofSeconds(30), "roadmap.events.DLT", 50, "interruption-test");
        return new OutboxPoller(kafka, claims, properties, deliveryProperties, metrics, "roadmap.events", organizations);
    }

    private static OutboxEventEntity event(UUID organization) {
        return OutboxEventEntity.builder().organizationId(organization).eventId(UUID.randomUUID())
                .eventType("NODE_COMPLETED").messageKey("student").payload("{}").build();
    }
}
