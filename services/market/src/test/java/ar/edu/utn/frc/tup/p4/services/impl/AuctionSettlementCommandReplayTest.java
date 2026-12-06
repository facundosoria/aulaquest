package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Timeout retries preserve the downstream idempotency identity and exact payload. */
class AuctionSettlementCommandReplayTest {
    @Test
    void replay_shouldRequeueSameEnvelope_withoutCreatingAnotherCommand() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        UUID id = UUID.randomUUID();
        OutboxEventEntity row = new OutboxEventEntity();
        row.setId(id);
        row.setPayload("canonical-envelope");
        row.setProcessed(true);
        row.setProcessedAt(Instant.now());
        row.setFailed(true);
        row.setAttempts(3);
        when(repository.findById(id)).thenReturn(Optional.of(row));
        Instant now = Instant.parse("2026-10-24T20:30:00Z");
        new AuctionSettlementCommandReplay(repository, Clock.fixed(now, ZoneOffset.UTC)).replay(id);
        assertThat(row.getId()).isEqualTo(id);
        assertThat(row.getPayload()).isEqualTo("canonical-envelope");
        assertThat(row.isProcessed()).isTrue();
        assertThat(row.isFailed()).isTrue();
        org.mockito.ArgumentCaptor<OutboxEventEntity> transport = org.mockito.ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(transport.capture());
        assertThat(transport.getValue().getId()).isNotEqualTo(id);
        assertThat(transport.getValue().getPayload()).isEqualTo(row.getPayload());
        assertThat(transport.getValue().isProcessed()).isFalse();
        assertThat(transport.getValue().getCreatedAt()).isEqualTo(now);

    }
}
