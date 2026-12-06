package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit test suite for {@link ModerationOutboxClaimer}.
 */
@DisplayName("Moderation Outbox Claimer Unit Tests")
class ModerationOutboxClaimerTest {

    private static final long LEASE_MS = 30_000L;

    @Test
    @DisplayName("Should request the configured batch of rows due now")
    void requestsTheConfiguredBatchOfRowsDueNow() {
        final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of());

        new ModerationOutboxClaimer(repository, 7, LEASE_MS).claimDue();

        verify(repository).claimPending(any(), eq(7));
    }

    @Test
    @DisplayName("Should return the rows claimed by the repository")
    void returnsTheRowsTheRepositoryClaimed() {
        final ModerationOutboxEvent event = event();
        final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        assertThat(new ModerationOutboxClaimer(repository, 50, LEASE_MS).claimDue()).containsExactly(event);
    }

    @Test
    @DisplayName("Should renew the lease of every claimed row by the configured duration")
    void renewsTheLeaseOfEveryClaimedRowByTheConfiguredDuration() {
        final ModerationOutboxEvent event = event();
        final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new ModerationOutboxClaimer(repository, 50, LEASE_MS).claimDue();
        final Instant after = Instant.now();

        assertThat(event.getNextAttemptAt())
                .isAfterOrEqualTo(before.plusMillis(LEASE_MS))
                .isBeforeOrEqualTo(after.plusMillis(LEASE_MS));
    }

    @Test
    @DisplayName("Should clamp the batch and lease values to at least one")
    void clampsTheBatchAndTheLeaseToAtLeastOne() {
        final ModerationOutboxEvent event = event();
        final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new ModerationOutboxClaimer(repository, 0, 0L).claimDue();

        verify(repository).claimPending(any(), eq(1));
        assertThat(event.getNextAttemptAt()).isAfterOrEqualTo(before.plusMillis(1L));
    }

    @Test
    @DisplayName("Should reject null repository in constructor")
    void rejectsNullRepository() {
        assertThatThrownBy(() -> new ModerationOutboxClaimer(null, 50, LEASE_MS))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("outboxRepository must not be null");
    }

    @Test
    @DisplayName("Should handle concurrent claim invocations across threads")
    void handlesConcurrentClaimInvocations() throws Exception {
        final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
        final ModerationOutboxEvent event1 = event();
        final ModerationOutboxEvent event2 = event();
        when(repository.claimPending(any(), anyInt()))
                .thenReturn(List.of(event1))
                .thenReturn(List.of(event2));

        final ModerationOutboxClaimer claimer = new ModerationOutboxClaimer(repository, 10, LEASE_MS);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        final CyclicBarrier barrier = new CyclicBarrier(2);

        final Callable<List<ModerationOutboxEvent>> task = () -> {
            barrier.await();
            return claimer.claimDue();
        };

        final Future<List<ModerationOutboxEvent>> f1 = pool.submit(task);
        final Future<List<ModerationOutboxEvent>> f2 = pool.submit(task);

        final List<ModerationOutboxEvent> res1 = f1.get(5, TimeUnit.SECONDS);
        final List<ModerationOutboxEvent> res2 = f2.get(5, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(res1).isNotEmpty();
        assertThat(res2).isNotEmpty();
        assertThat(res1).doesNotContainAnyElementsOf(res2);
    }

    private static ModerationOutboxEvent event() {
        return ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-1")
                .eventType("MODERATION_REQUESTED")
                .payload("{\"test\":\"data\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(OffsetDateTime.now())
                .nextAttemptAt(Instant.now())
                .build();
    }
}
