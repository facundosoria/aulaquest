package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SilentAiWaitExpirationTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-05T18:00:00Z"), ZoneId.of("UTC"));
    private static final LocalDateTime CUTOFF = LocalDateTime.now(CLOCK).minusMinutes(60);

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptRewardFinalizer finalizer = mock(AttemptRewardFinalizer.class);

    @Test
    void closesNeutrallyTheSilentWaitsOlderThanTheTimeout() {
        UUID silentId = UUID.fromString("c1c1c1c1-c1c1-c1c1-c1c1-c1c1c1c1c1c1");
        when(attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, CUTOFF)).thenReturn(List.of(waiting(silentId)));
        when(finalizer.resolveAiInput(silentId, null)).thenReturn(state(AttemptRewardFinalizer.AiInputState.UNANNOUNCED));
        when(finalizer.finalizeSilentWait(silentId, CUTOFF)).thenReturn(true);

        assertThat(phase(60).expire()).isEqualTo(1);

        verify(finalizer).finalizeSilentWait(silentId, CUTOFF);
    }

    @Test
    void anAnnouncedEvaluationKeepsTheCorrectionDeadlineInsteadOfTheSilentTimeout() {
        UUID announcedId = UUID.fromString("c2c2c2c2-c2c2-c2c2-c2c2-c2c2c2c2c2c2");
        when(attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, CUTOFF)).thenReturn(List.of(waiting(announcedId)));
        when(finalizer.resolveAiInput(announcedId, null)).thenReturn(state(AttemptRewardFinalizer.AiInputState.PENDING));

        assertThat(phase(60).expire()).isZero();

        verify(finalizer, never()).finalizeSilentWait(any(), any());
    }

    @Test
    void aDeclinedFinalizationIsNotCounted() {
        UUID id = UUID.fromString("c3c3c3c3-c3c3-c3c3-c3c3-c3c3c3c3c3c3");
        when(attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, CUTOFF)).thenReturn(List.of(waiting(id)));
        when(finalizer.resolveAiInput(id, null)).thenReturn(state(AttemptRewardFinalizer.AiInputState.UNANNOUNCED));
        when(finalizer.finalizeSilentWait(id, CUTOFF)).thenReturn(false);

        assertThat(phase(60).expire()).isZero();
    }

    @Test
    void aFailureOnOneAttemptDoesNotStopTheOthers() {
        UUID failing = UUID.fromString("c4c4c4c4-c4c4-c4c4-c4c4-c4c4c4c4c4c4");
        UUID healthy = UUID.fromString("c5c5c5c5-c5c5-c5c5-c5c5-c5c5c5c5c5c5");
        when(attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, CUTOFF))
                .thenReturn(List.of(waiting(failing), waiting(healthy)));
        when(finalizer.resolveAiInput(failing, null)).thenThrow(new IllegalStateException("boom"));
        when(finalizer.resolveAiInput(healthy, null)).thenReturn(state(AttemptRewardFinalizer.AiInputState.UNANNOUNCED));
        when(finalizer.finalizeSilentWait(healthy, CUTOFF)).thenReturn(true);

        assertThat(phase(60).expire()).isEqualTo(1);

        verify(finalizer).finalizeSilentWait(healthy, CUTOFF);
    }

    @Test
    void aZeroOrNegativeTimeoutDisablesTheCapWithoutReadingAnything() {
        assertThat(phase(0).expire()).isZero();
        assertThat(phase(-5).expire()).isZero();

        verifyNoInteractions(attempts, finalizer);
    }

    @Test
    void usesTheConfiguredTimeoutToComputeTheCutoff() {
        when(attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, LocalDateTime.now(CLOCK).minusMinutes(15)))
                .thenReturn(List.of());

        assertThat(phase(15).expire()).isZero();

        verify(attempts).findOverdueAiPending(AttemptStatus.SUBMITTED, LocalDateTime.now(CLOCK).minusMinutes(15));
    }

    private SilentAiWaitExpiration phase(long timeoutMinutes) {
        return new SilentAiWaitExpiration(attempts, finalizer, new AttemptAiWaitProperties(true, timeoutMinutes), CLOCK);
    }

    private static AttemptRewardFinalizer.AiInput state(AttemptRewardFinalizer.AiInputState state) {
        return new AttemptRewardFinalizer.AiInput(state, null);
    }

    private AttemptEntity waiting(UUID id) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id).status(AttemptStatus.SUBMITTED).aiEvaluationPending(true).build();
    }
}
