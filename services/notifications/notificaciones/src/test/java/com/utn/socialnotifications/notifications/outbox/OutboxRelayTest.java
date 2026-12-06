package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

class OutboxRelayTest {

    private static final long BASE_MS = 3_000L;
    private static final long MAX_MS = 60_000L;
    private static final long TIMEOUT_MS = 200L;
    private static final long MAX_BLOCK_MS = 100L;
    private static final long LEASE_MS = 60_000L;

    private final OutboxClaimer claimer = mock(OutboxClaimer.class);
    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final OutboxRelay relay = new OutboxRelay(claimer, repository, kafkaTemplate, 2, BASE_MS, MAX_MS,
            TIMEOUT_MS, LEASE_MS, MAX_BLOCK_MS);

    @Test
    void publishesTheClaimedRowAndMarksItPublished() {
        final OutboxEvent event = pending("roster-9");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.publishPending();

        verify(kafkaTemplate).send(eq("notifications.events"), eq("roster-9"), eq("{\"ok\":true}"));
        verify(repository).save(event);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    void usesTheAggregateIdAsKeyWhenTheRowHasNone() {
        final OutboxEvent event = pending(null);
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.publishPending();

        verify(kafkaTemplate).send(eq("notifications.events"), eq(event.getAggregateId().toString()),
                eq("{\"ok\":true}"));
    }

    @Test
    void aBrokerOutageNeverExhaustsTheRowNoMatterHowManyAttemptsItTakes() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

        // The cap is two, so a permanent failure would be FAILED by now.
        for (int attempt = 0; attempt < 6; attempt++) {
            relay.publishPending();
        }

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(6);
        assertThat(event.getLastError()).contains("broker down");
    }

    @Test
    void aFailedRowWaitsForItsNextAttemptInsteadOfBeingDueAgainAtOnce() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

        final Instant before = Instant.now();
        relay.publishPending();

        assertThat(event.getNextAttemptAt()).isAfterOrEqualTo(before.plusMillis(BASE_MS));
    }

    @Test
    void theBackoffStopsAtTheConfiguredCeiling() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

        for (int attempt = 0; attempt < 40; attempt++) {
            relay.publishPending();
        }

        assertThat(event.getNextAttemptAt()).isBeforeOrEqualTo(Instant.now().plusMillis(MAX_MS));
        assertThat(event.getNextAttemptAt()).isAfter(Instant.now().plusMillis(MAX_MS - 5_000L));
    }

    @Test
    void aSendThatNeverAnswersCountsAsABrokerOutage() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(new CompletableFuture<>());

        relay.publishPending();
        relay.publishPending();
        relay.publishPending();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(3);
    }

    @Test
    void theTickStopsAtTheFirstBrokerFailureSoTheRestOfTheBatchKeepsItsLease() {
        final OutboxEvent first = pending("a");
        final OutboxEvent second = pending("b");
        when(claimer.claimDue()).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

        relay.publishPending();

        verify(kafkaTemplate, times(1)).send(anyString(), anyString(), anyString());
        verify(repository, never()).save(second);
        assertThat(second.getAttempts()).isZero();
    }

    @Test
    void aRowTheBrokerRefusesIsMarkedFailedAfterTheAttemptCap() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RecordTooLargeException("too big")));

        relay.publishPending();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);

        relay.publishPending();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(event.getLastError()).contains("too big");
    }

    @Test
    void aRefusedRowDoesNotStopTheRestOfTheBatch() {
        final OutboxEvent refused = pending("refused");
        final OutboxEvent fine = pending("fine");
        when(claimer.claimDue()).thenReturn(List.of(refused, fine));
        when(kafkaTemplate.send(anyString(), eq("refused"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RecordTooLargeException("too big")));
        when(kafkaTemplate.send(anyString(), eq("fine"), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.publishPending();

        assertThat(refused.getAttempts()).isEqualTo(1);
        assertThat(fine.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    void aSynchronousSendFailureIsTreatedLikeAnAsynchronousOne() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("closed"));

        relay.publishPending();
        relay.publishPending();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
    }

    @Test
    void aFailureWithoutAMessageStoresTheExceptionName() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException()));

        relay.publishPending();

        assertThat(event.getLastError()).isEqualTo("IllegalStateException");
    }

    @Test
    void anInterruptedSendKeepsTheRowPendingAndRestoresTheInterruptFlag() {
        final OutboxEvent event = pending("roster-1");
        when(claimer.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(new CompletableFuture<>());
        Thread.currentThread().interrupt();

        relay.publishPending();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(1);
    }

    @Test
    void theTickStopsWhenTheLeaseLeftCannotCoverAnotherSend() {
        // A lease of 1 s and a worst case of 300 ms per send (200 ms of acknowledgement plus 100 ms of
        // metadata): after a first send that takes 800 ms, only 200 ms of lease are left.
        final OutboxRelay shortLease = new OutboxRelay(claimer, repository, kafkaTemplate, 2, BASE_MS, MAX_MS,
                TIMEOUT_MS, 1_000L, MAX_BLOCK_MS);
        final OutboxEvent first = pending("slow");
        final OutboxEvent second = pending("late");
        when(claimer.claimDue()).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), eq("slow"), anyString())).thenAnswer(invocation -> {
            Thread.sleep(800L);
            return CompletableFuture.completedFuture(null);
        });

        shortLease.publishPending();

        assertThat(first.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        verify(kafkaTemplate, never()).send(anyString(), eq("late"), anyString());
        verify(repository, never()).save(second);
        assertThat(second.getAttempts()).isZero();
    }

    @Test
    void aLeaseThatCoversTheWholeBatchPublishesEveryRow() {
        final OutboxEvent first = pending("a");
        final OutboxEvent second = pending("b");
        when(claimer.claimDue()).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        relay.publishPending();

        assertThat(first.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(second.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    void aLeaseThatCannotCoverEvenOneSendIsRefusedAtStartup() {
        assertThatThrownBy(() -> new OutboxRelay(claimer, repository, kafkaTemplate, 2, BASE_MS, MAX_MS,
                TIMEOUT_MS, 300L, MAX_BLOCK_MS))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.outbox.lease-ms");
    }

    @Test
    void doesNothingWhenNothingIsDue() {
        when(claimer.claimDue()).thenReturn(List.of());

        relay.publishPending();

        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
    }

    private OutboxEvent pending(final String messageKey) {
        final OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "MAIL_DELIVERY_RESULT", "mail_log",
                UUID.randomUUID(), "notifications.events", "{\"ok\":true}", Instant.now());
        event.assignMessageKey(messageKey);
        return event;
    }
}
