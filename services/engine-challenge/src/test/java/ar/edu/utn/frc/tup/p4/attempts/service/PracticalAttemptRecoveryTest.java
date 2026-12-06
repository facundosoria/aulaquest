package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;

class PracticalAttemptRecoveryTest {
    private AttemptRepository repository;
    private PracticalAttemptFactReader facts;
    private AttemptFactTransitions transitions;
    private PracticalAttemptRecovery recovery;

    @BeforeEach
    void setUp() {
        repository = mock(AttemptRepository.class);
        facts = mock(PracticalAttemptFactReader.class);
        transitions = mock(AttemptFactTransitions.class);
        recovery = new PracticalAttemptRecovery(repository, facts, transitions, 25);
    }

    @Test
    void exposesPracticalRecoveryMetadata() {
        assertThat(recovery.challengeType()).isEqualTo(ChallengeType.PRACTICAL);
        assertThat(recovery.receiptPrefix()).isEqualTo("motor-practical-recovery:");
    }

    @Test
    void delegatesSubmissionReads() {
        UUID attemptId = UUID.randomUUID();
        Instant submittedAt = Instant.parse("2026-10-14T12:00:00Z");
        when(facts.findSubmission(attemptId)).thenReturn(Optional.of(submittedAt));

        assertThat(recovery.findSubmission(attemptId)).contains(submittedAt);
        verify(facts).findSubmission(attemptId);
    }

    @Test
    void hidesPartialCorrectionsUntilTheProviderFinishes() {
        UUID attemptId = UUID.randomUUID();
        when(facts.findCorrection(attemptId))
                .thenReturn(Optional.of(new CorrectionFact("PARTIAL_PENDING", new BigDecimal("80"))));

        assertThat(recovery.findCorrection(attemptId)).isEmpty();
        verify(facts).findCorrection(attemptId);
    }

    @Test
    void exposesCompletedCorrections() {
        UUID attemptId = UUID.randomUUID();
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("80.50"));
        when(facts.findCorrection(attemptId)).thenReturn(Optional.of(correction));

        assertThat(recovery.findCorrection(attemptId)).contains(correction);
    }

    @Test
    void createsStableScoreKeysForGradedAndUngradedCorrections() {
        assertThat(recovery.correctionScoreKey(new CorrectionFact("COMPLETED", new BigDecimal("80.500"))))
                .isEqualTo("80.5");
        assertThat(recovery.correctionScoreKey(new CorrectionFact("COMPLETED", null)))
                .isEqualTo("ungraded");
    }

    @Test
    void reconcileQueriesOnlyActivePracticalAttempts() {
        when(repository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(new SliceImpl<>(List.of()));

        recovery.reconcile();

        verify(repository).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class));
    }

    @Test
    void rejectsNonPositiveBatchSizes() {
        assertThatThrownBy(() -> new PracticalAttemptRecovery(repository, facts, transitions, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation batch size must be positive");
        assertThatThrownBy(() -> new PracticalAttemptRecovery(repository, facts, transitions, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation batch size must be positive");
    }

    @Test
    void rejectsNonPositiveLostAttemptGraces() {
        assertThatThrownBy(() -> recovery.setLostAttemptGrace(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation lost attempt grace must be positive");
        assertThatThrownBy(() -> recovery.setLostAttemptGrace(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation lost attempt grace must be positive");
    }
}
