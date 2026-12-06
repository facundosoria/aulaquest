package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.fixtures.TheoreticalTestFixtures;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;

/**
 * Pruebas unitarias para TheoreticalAttemptRecovery verificando el contrato de la estrategia de recuperación teórica.
 */
class TheoreticalAttemptRecoveryTest {

    private AttemptRepository repository;
    private TheoreticalAttemptFactReader factReader;
    private AttemptFactTransitions factTransitions;
    private TheoreticalAttemptRecovery recovery;

    @BeforeEach
    void setUp() {
        repository = mock(AttemptRepository.class);
        factReader = mock(TheoreticalAttemptFactReader.class);
        factTransitions = mock(AttemptFactTransitions.class);
        recovery = new TheoreticalAttemptRecovery(repository, factReader, factTransitions, 25);
    }

    @Nested
    @DisplayName("G09-HU18 Task #7037: Strategy Contract Metadata Tests")
    class MetadataTests {

        @Test
        @DisplayName("challengeType returns THEORETICAL")
        void challengeTypeReturnsTheoretical() {
            assertThat(recovery.challengeType()).isEqualTo(ChallengeType.THEORETICAL);
        }

        @Test
        @DisplayName("receiptPrefix returns motor-theoretical-recovery: namespace")
        void receiptPrefixReturnsCorrectNamespace() {
            assertThat(recovery.receiptPrefix()).isEqualTo("motor-theoretical-recovery:");
        }

        @Test
        @DisplayName("correctionScoreKey strips trailing zeros cleanly")
        void correctionScoreKeyStripsTrailingZeros() {
            CorrectionFact fact1 = new CorrectionFact("COMPLETED", new BigDecimal("85.50"));
            assertThat(recovery.correctionScoreKey(fact1)).isEqualTo("85.5");

            CorrectionFact fact2 = new CorrectionFact("COMPLETED", new BigDecimal("100.00"));
            assertThat(recovery.correctionScoreKey(fact2)).isEqualTo("100");

            CorrectionFact fact3 = new CorrectionFact("COMPLETED", new BigDecimal("0.000"));
            assertThat(recovery.correctionScoreKey(fact3)).isEqualTo("0");

            CorrectionFact fact4 = new CorrectionFact("COMPLETED", new BigDecimal("74.125"));
            assertThat(recovery.correctionScoreKey(fact4)).isEqualTo("74.125");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7037: Fact Delegation Tests")
    class DelegationTests {

        @Test
        @DisplayName("findSubmission delegates directly to TheoreticalAttemptFactReader")
        void findSubmissionDelegatesToFactReader() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
            Instant expectedInstant = TheoreticalTestFixtures.DEFAULT_SUBMISSION_INSTANT;

            when(factReader.findSubmission(attemptId)).thenReturn(Optional.of(expectedInstant));

            Optional<Instant> result = recovery.findSubmission(attemptId);

            assertThat(result).isPresent().contains(expectedInstant);
            verify(factReader).findSubmission(attemptId);
        }

        @Test
        @DisplayName("findCorrection delegates directly to TheoreticalAttemptFactReader")
        void findCorrectionDelegatesToFactReader() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
            CorrectionFact expectedFact = TheoreticalTestFixtures.buildCorrectionFact("COMPLETED",
                    TheoreticalTestFixtures.PASSING_GRADE);

            when(factReader.findCorrection(attemptId)).thenReturn(Optional.of(expectedFact));

            Optional<CorrectionFact> result = recovery.findCorrection(attemptId);

            assertThat(result).isPresent().contains(expectedFact);
            verify(factReader).findCorrection(attemptId);
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7037: Reconcile Execution & Invariants")
    class ReconcileExecutionTests {

        @Test
        @DisplayName("reconcile delegates to sweep and queries theoretical candidates")
        void reconcileDelegatesToSweep() {
            AttemptEntity candidate = TheoreticalTestFixtures.buildAttemptEntity(AttemptStatus.SUBMITTED);
            when(repository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                    eq(ChallengeType.THEORETICAL),
                    eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                    any(Pageable.class)))
                    .thenReturn(new SliceImpl<>(List.of(candidate)));

            when(factReader.findCorrection(candidate.getId())).thenReturn(Optional.empty());

            recovery.reconcile();

            verify(repository).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                    eq(ChallengeType.THEORETICAL),
                    eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                    any(Pageable.class));
        }

        @Test
        @DisplayName("Constructor rejects batch size less than one")
        void constructorRejectsInvalidBatchSize() {
            assertThatThrownBy(() -> new TheoreticalAttemptRecovery(repository, factReader, factTransitions, 0))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Theoretical reconciliation batch size must be positive");

            assertThatThrownBy(() -> new TheoreticalAttemptRecovery(repository, factReader, factTransitions, -10))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Theoretical reconciliation batch size must be positive");
        }
    }
}
