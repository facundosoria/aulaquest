package com.utn.socialnotifications.chat.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The claim is the only thing standing between several replicas and a double publish, so these
 * tests pin what the claimer asks the database for and what it does with the answer.
 */
class ChatOutboxClaimerTest {

    /** Lease used by every case unless it says otherwise. */
    private static final long LEASE_MS = 30_000L;

    @Test
    void requestsTheConfiguredBatchOfRowsDueNow() {
        final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of());

        new ChatOutboxClaimer(repository, 7, LEASE_MS).claimDue();

        verify(repository).claimPending(any(), eq(7));
    }

    @Test
    void returnsTheRowsTheRepositoryClaimed() {
        final ChatOutboxEvent event = event();
        final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final List<ChatOutboxEvent> claimed = new ChatOutboxClaimer(repository, 50, LEASE_MS).claimDue();

        assertThat(claimed).containsExactly(event);
    }

    @Test
    void renewsTheLeaseOfEveryClaimedRowByTheConfiguredDuration() {
        final ChatOutboxEvent event = event();
        final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new ChatOutboxClaimer(repository, 50, LEASE_MS).claimDue();
        final Instant after = Instant.now();

        assertThat(event.getNextAttemptAt())
                .isAfterOrEqualTo(before.plusMillis(LEASE_MS))
                .isBeforeOrEqualTo(after.plusMillis(LEASE_MS));
    }

    @Test
    void claimsNothingWhenNothingIsDue() {
        final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of());

        assertThat(new ChatOutboxClaimer(repository, 50, LEASE_MS).claimDue()).isEmpty();
    }

    @Test
    void clampsTheBatchAndTheLeaseToAtLeastOne() {
        final ChatOutboxEvent event = event();
        final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);
        when(repository.claimPending(any(), anyInt())).thenReturn(List.of(event));

        final Instant before = Instant.now();
        new ChatOutboxClaimer(repository, 0, 0L).claimDue();

        verify(repository).claimPending(any(), eq(1));
        assertThat(event.getNextAttemptAt()).isAfterOrEqualTo(before.plusMillis(1));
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
}
