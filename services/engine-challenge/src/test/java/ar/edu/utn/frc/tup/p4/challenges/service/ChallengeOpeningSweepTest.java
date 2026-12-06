package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.any;
import java.util.ArrayList;
import java.util.stream.IntStream;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class ChallengeOpeningSweepTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 14, 10, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-14T10:00:00Z"), ZoneOffset.UTC);

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ChallengeLifecycle lifecycle;

    private ChallengeOpeningSweep sweep;

    @BeforeEach
    void setUp() {
        sweep = new ChallengeOpeningSweep(challenges, lifecycle, CLOCK, 30_000);
    }

    @Test
    @DisplayName("Publishes due drafts, schedules retries, and isolates a failed challenge")
    void processesDueDraftsIndependently() {
        UUID publishedId = UUID.randomUUID();
        UUID notReadyId = UUID.randomUUID();
        UUID failingId = UUID.randomUUID();
        when(challenges.findDueForPublication(ChallengeStatus.DRAFT, NOW, PageRequest.of(0, ChallengeOpeningSweep.BATCH)))
                .thenReturn(List.of(publishedId, notReadyId, failingId));
        when(lifecycle.publishDue(publishedId, NOW.plusSeconds(30))).thenReturn(true);
        when(lifecycle.publishDue(notReadyId, NOW.plusSeconds(30))).thenReturn(false);
        when(lifecycle.publishDue(failingId, NOW.plusSeconds(30))).thenThrow(new IllegalStateException("transient"));

        assertThat(sweep.publishDue()).isEqualTo(1);

        verify(lifecycle).publishDue(publishedId, NOW.plusSeconds(30));
        verify(lifecycle).publishDue(notReadyId, NOW.plusSeconds(30));
        verify(lifecycle).publishDue(failingId, NOW.plusSeconds(30));
    }

    @Test
    void persistentFailuresDoNotMonopolizeTheNextBatch() {
        List<UUID> candidates = new ArrayList<>(IntStream.range(0, 51).mapToObj(index -> UUID.randomUUID()).toList());
        UUID ready = candidates.get(50);
        when(challenges.findDueForPublication(any(), any(), any())).thenAnswer(call ->
                candidates.stream().limit(ChallengeOpeningSweep.BATCH).toList());
        when(lifecycle.publishDue(any(), any())).thenAnswer(call -> {
            if (ready.equals(call.getArgument(0))) {
                return true;
            }
            throw new IllegalStateException("persistent downstream failure");
        });
        doAnswer(call -> {
            candidates.remove(call.getArgument(0));
            return null;
        }).when(lifecycle).deferPublication(any(), any());
        assertThat(sweep.publishDue()).isZero();
        assertThat(sweep.publishDue()).isEqualTo(1);
        verify(lifecycle).publishDue(ready, NOW.plusSeconds(30));
    }

    @Test
    @DisplayName("Returns zero when no draft is due")
    void returnsZeroWhenNothingIsDue() {
        when(challenges.findDueForPublication(ChallengeStatus.DRAFT, NOW, PageRequest.of(0, ChallengeOpeningSweep.BATCH)))
                .thenReturn(List.of());

        assertThat(sweep.publishDue()).isZero();
    }
}
