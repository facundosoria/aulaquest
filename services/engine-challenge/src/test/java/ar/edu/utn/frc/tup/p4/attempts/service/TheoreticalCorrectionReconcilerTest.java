package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TheoreticalCorrectionReconcilerTest {

    @Test
    void returnsFalseWhenReaderOrTransitionsNull() {
        TheoreticalCorrectionReconciler reconcilerBothNull = new TheoreticalCorrectionReconciler(null, null);
        assertThat(reconcilerBothNull.tryRecoverCorrection(UUID.randomUUID(), false)).isFalse();

        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        TheoreticalCorrectionReconciler reconcilerTransitionsNull = new TheoreticalCorrectionReconciler(reader, null);
        assertThat(reconcilerTransitionsNull.tryRecoverCorrection(UUID.randomUUID(), false)).isFalse();

        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconcilerReaderNull = new TheoreticalCorrectionReconciler(null, transitions);
        assertThat(reconcilerReaderNull.tryRecoverCorrection(UUID.randomUUID(), false)).isFalse();
    }

    @Test
    void returnsTrueAndAppliesCorrectionWhenPresentInTheoreticalService() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);

        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact("COMPLETED", BigDecimal.valueOf(90));
        when(reader.findCorrection(attemptId)).thenReturn(Optional.of(fact));

        boolean recovered = reconciler.tryRecoverCorrection(attemptId, false);

        assertThat(recovered).isTrue();
        verify(transitions).correctAttempt(any(), eq(attemptId), eq(fact), eq(ChallengeType.THEORETICAL));
    }

    @Test
    void rectifiedGradeIsNotAppliedAndKeepsTheAttemptFromExpiring() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);
        UUID attemptId = UUID.randomUUID();
        when(reader.findCorrection(attemptId))
                .thenReturn(Optional.of(new CorrectionFact("COMPLETED", BigDecimal.valueOf(80), null, 2)));

        assertThat(reconciler.tryRecoverCorrection(attemptId, false)).isTrue();

        verify(transitions, never()).correctAttempt(any(), any(), any(), any());
    }

    @Test
    void returnsFalseWhenCorrectionNotPresentInTheoreticalService() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);

        UUID attemptId = UUID.randomUUID();
        when(reader.findCorrection(attemptId)).thenReturn(Optional.empty());

        boolean recovered = reconciler.tryRecoverCorrection(attemptId, false);

        assertThat(recovered).isFalse();
        verify(transitions, never()).correctAttempt(any(), any(), any(), any());
    }

    @Test
    void missingFinalizationDoesNotPreventTheCorrectionDeadlineFromExpiring() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);
        UUID attemptId = UUID.randomUUID();
        when(reader.findSubmission(attemptId)).thenReturn(Optional.empty());

        assertThat(reconciler.tryRecoverCorrection(attemptId, true)).isFalse();

        verify(reader, never()).findCorrection(any());
        verify(transitions, never()).correctAttempt(any(), any(), any(), any());
    }

    @Test
    void pendingTimeoutSubmissionIsConfirmedBeforeCorrectionRecovery() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);
        UUID attemptId = UUID.randomUUID();
        Instant submittedAt = Instant.parse("2026-10-14T15:30:00Z");
        CorrectionFact fact = new CorrectionFact("COMPLETED", BigDecimal.valueOf(70));
        when(reader.findSubmission(attemptId)).thenReturn(Optional.of(submittedAt));
        when(reader.findCorrection(attemptId)).thenReturn(Optional.of(fact));

        assertThat(reconciler.tryRecoverCorrection(attemptId, true)).isTrue();

        verify(transitions).applyFinalization(any(), eq(attemptId), eq(submittedAt), eq(ChallengeType.THEORETICAL));
        verify(transitions).correctAttempt(any(), eq(attemptId), eq(fact), eq(ChallengeType.THEORETICAL));
    }

    @Test
    void returnsFalseWhenReaderThrowsException() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, transitions);

        UUID attemptId = UUID.randomUUID();
        when(reader.findCorrection(attemptId)).thenThrow(new RuntimeException("Connection error"));

        boolean recovered = reconciler.tryRecoverCorrection(attemptId, false);

        assertThat(recovered).isFalse();
        verify(transitions, never()).correctAttempt(any(), any(), any(), any());
    }

    @Test
    void aSubmissionWaitingForAProfessorIsReportedAsManual() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(reader, null);
        UUID attemptId = UUID.randomUUID();
        when(reader.isAwaitingManualCorrection(attemptId)).thenReturn(true);

        assertThat(reconciler.awaitsManualCorrection(attemptId)).isTrue();
    }

    @Test
    void aSubmissionNotWaitingForAProfessorOrWithoutReaderIsNotManual() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        UUID attemptId = UUID.randomUUID();
        when(reader.isAwaitingManualCorrection(attemptId)).thenReturn(false);

        assertThat(new TheoreticalCorrectionReconciler(reader, null).awaitsManualCorrection(attemptId)).isFalse();
        assertThat(new TheoreticalCorrectionReconciler(null, null).awaitsManualCorrection(attemptId)).isFalse();
    }

    @Test
    void anUnreadableTema04KeepsTheAttemptWaitingInsteadOfExpiringIt() {
        TheoreticalAttemptFactReader reader = mock(TheoreticalAttemptFactReader.class);
        UUID attemptId = UUID.randomUUID();
        when(reader.isAwaitingManualCorrection(attemptId)).thenThrow(new IllegalStateException("Tema 04 down"));

        assertThat(new TheoreticalCorrectionReconciler(reader, null).awaitsManualCorrection(attemptId)).isTrue();
    }
}
