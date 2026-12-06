package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Isolated unit tests for the automatic-correction timeout. */
class AutoEvaluationTimeoutSweepTest {

    private static final Instant NOW = Instant.parse("2026-11-02T10:00:00Z");
    private static final LocalDateTime CUTOFF = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC).minusMinutes(15);

    private AttemptRepository attempts;
    private AttemptExceptionalClosure closures;
    private TheoreticalCorrectionReconciler reconciler;
    private AutoEvaluationTimeoutSweep sweep;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        when(attempts.isAutomaticTheoreticalCorrection(any())).thenReturn(true);
        closures = mock(AttemptExceptionalClosure.class);
        reconciler = mock(TheoreticalCorrectionReconciler.class);
        sweep = new AutoEvaluationTimeoutSweep(
                attempts, closures, reconciler, 15L, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("closes the theoretical attempts submitted past the automatic-correction timeout")
    void closesOverdueTheoreticalAttempts() {
        AttemptEntity hung = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(hung));
        when(closures.closeAutoEvaluationAsExpired(eq(hung.getId()), any())).thenReturn(true);

        assertThat(sweep.expireOverdue()).isEqualTo(1);
        verify(closures).closeAutoEvaluationAsExpired(eq(hung.getId()), any());
    }

    @Test
    @DisplayName("gives the lost correction one last chance before closing the attempt")
    void recoversTheCorrectionBeforeClosing() {
        AttemptEntity recoverable = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(recoverable));
        when(reconciler.tryRecoverCorrection(eq(recoverable.getId()), any(Boolean.class))).thenReturn(true);

        assertThat(sweep.expireOverdue()).isZero();
        verify(closures, never()).closeAutoEvaluationAsExpired(any(), any());
    }

    @Test
    @DisplayName("one failing attempt never stops the rest of the sweep")
    void keepsGoingWhenOneAttemptFails() {
        AttemptEntity failing = attempt();
        AttemptEntity other = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(failing, other));
        when(closures.closeAutoEvaluationAsExpired(eq(failing.getId()), any()))
                .thenThrow(new IllegalStateException("row locked"));
        when(closures.closeAutoEvaluationAsExpired(eq(other.getId()), any())).thenReturn(true);

        assertThat(sweep.expireOverdue()).isEqualTo(1);
        verify(closures).closeAutoEvaluationAsExpired(eq(other.getId()), any());
    }

    @Test
    @DisplayName("uses the configured timeout as the cutoff")
    void usesTheConfiguredTimeoutAsCutoff() {
        when(attempts.findOverdueByChallengeType(any(), any(), any())).thenReturn(List.of());

        sweep.expireOverdue();

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(attempts).findOverdueByChallengeType(
                eq(AttemptStatus.SUBMITTED), cutoff.capture(), eq(ChallengeType.THEORETICAL));
        assertThat(cutoff.getValue()).isEqualTo(CUTOFF);
    }

    @Test
    void leavesInstructorCorrectionsOutsideTheShortDeadline() {
        AttemptEntity manual = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(manual));
        when(attempts.isAutomaticTheoreticalCorrection(manual.getId())).thenReturn(false);
        assertThat(sweep.expireOverdue()).isZero();
        verify(closures, never()).closeAutoEvaluationAsExpired(any(), any());
        verify(reconciler, never()).tryRecoverCorrection(any(), any(Boolean.class));
    }

    @Test
    @DisplayName("leaves a submission Tema 04 holds for a professor to the theoretical correction deadline")
    void leavesSubmissionsWaitingForAProfessorOpen() {
        AttemptEntity openAnswer = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(openAnswer));
        when(reconciler.awaitsManualCorrection(openAnswer.getId())).thenReturn(true);

        assertThat(sweep.expireOverdue()).isZero();
        verify(closures, never()).closeAutoEvaluationAsExpired(any(), any());
    }

    @Test
    @DisplayName("still closes the automatic correction that hung when nobody is correcting it")
    void stillClosesAHungAutomaticCorrection() {
        AttemptEntity hung = attempt();
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, CUTOFF, ChallengeType.THEORETICAL))
                .thenReturn(List.of(hung));
        when(reconciler.awaitsManualCorrection(hung.getId())).thenReturn(false);
        when(closures.closeAutoEvaluationAsExpired(eq(hung.getId()), any())).thenReturn(true);

        assertThat(sweep.expireOverdue()).isEqualTo(1);
    }

    private static AttemptEntity attempt() {
        return AttemptEntity.builder()
                .id(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(CUTOFF.minusMinutes(1))
                .build();
    }
}
