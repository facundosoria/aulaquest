package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The claim is the only thing standing between several replicas and a double publish, so these
 * tests pin what the claimer asks the database for and what it does with the answer.
 */
class OutboxClaimerTest {

    private static final long LEASE_MS = 30_000L;

    @Test
    void requestsTheConfiguredBatchOfRowsDueNow() {
        final OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of());

        new OutboxClaimer(repository, 7, LEASE_MS).claimDue();

        verify(repository).claimPending(any(), eq(7));
    }

    @Test
    void returnsTheRowsTheRepositoryClaimed() {
        final OutboxEvent event = event();
        final OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        assertThat(new OutboxClaimer(repository, 50, LEASE_MS).claimDue()).containsExactly(event);
    }

    @Test
    void renewsTheLeaseOfEveryClaimedRowByTheConfiguredDuration() {
        final OutboxEvent event = event();
        final OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new OutboxClaimer(repository, 50, LEASE_MS).claimDue();
        final Instant after = Instant.now();

        assertThat(event.getNextAttemptAt())
                .isAfterOrEqualTo(before.plusMillis(LEASE_MS))
                .isBeforeOrEqualTo(after.plusMillis(LEASE_MS));
    }

    @Test
    void clampsTheBatchAndTheLeaseToAtLeastOne() {
        final OutboxEvent event = event();
        final OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new OutboxClaimer(repository, 0, 0L).claimDue();

        verify(repository).claimPending(any(), eq(1));
        assertThat(event.getNextAttemptAt()).isAfterOrEqualTo(before.plusMillis(1L));
    }

    private static OutboxEvent event() {
        return new OutboxEvent(UUID.randomUUID(), "TYPE", "AGG", UUID.randomUUID(), "topic", "{}",
                Instant.parse("2026-10-01T10:00:00Z"));
    }
}
