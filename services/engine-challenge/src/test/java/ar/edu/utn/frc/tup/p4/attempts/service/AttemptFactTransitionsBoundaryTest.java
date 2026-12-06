package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests focusing on boundary validation, contract constraints,
 * and state transition failure cases in AttemptFactTransitions.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class AttemptFactTransitionsBoundaryTest {

    @Mock
    private AttemptRepository attempts;

    @Mock
    private ChallengeVersionRepository versions;

    @Mock
    private ChallengeRepository challenges;

    @Mock
    private PracticalAttemptEventReceiptRepository receipts;

    @Mock
    private AttemptResolutionDuration resolutionDuration;

    @Mock
    private AttemptCompletionService completion;

    @Mock
    private AttemptClosureOutbox closures;

    @Mock
    private AttemptCriterionScoreRepository criterionScores;

    private AttemptFactTransitions factTransitions;

    private final Clock fixedClock = Clock.fixed(
            Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        factTransitions = new AttemptFactTransitions(
                attempts,
                versions,
                challenges,
                receipts,
                resolutionDuration,
                completion,
                closures,
                criterionScores);
        factTransitions.setClock(fixedClock);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when completed quality is negative")
    void shouldThrowWhenCompletedQualityIsNegative() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(-0.01),
                "corr-1",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Completed practical correction needs a valid score");

        verifyNoInteractions(attempts);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when completed quality exceeds 100")
    void shouldThrowWhenCompletedQualityExceedsMax() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(100.01),
                "corr-2",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Completed practical correction needs a valid score");

        verifyNoInteractions(attempts);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when completed quality scale exceeds 2")
    void shouldThrowWhenCompletedQualityScaleExceedsTwo() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                new BigDecimal("85.125"),
                "corr-3",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Completed practical correction needs a valid score");

        verifyNoInteractions(attempts);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when completed quality is null")
    void shouldThrowWhenCompletedQualityIsNull() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                null,
                "corr-4",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Completed practical correction needs a valid score");

        verifyNoInteractions(attempts);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when ungraded correction carries a score")
    void shouldThrowWhenUngradedCorrectionCarriesScore() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "NO_COMPILE",
                BigDecimal.valueOf(50),
                "corr-5",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("An ungraded practical correction needs a reason and no score");

        verifyNoInteractions(attempts);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when status is null or blank")
    void shouldThrowWhenStatusIsBlank() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "   ",
                null,
                "corr-6",
                1,
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("An ungraded practical correction needs a reason and no score");
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when minimums applied to theoretical challenge")
    void shouldThrowWhenMinimumsAppliedToTheoreticalChallenge() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(80),
                "corr-7",
                1,
                true,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums only apply to completed practical corrections");
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when minimums applied to ungraded status")
    void shouldThrowWhenMinimumsAppliedToUngradedStatus() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "NO_COMPILE",
                null,
                "corr-8",
                1,
                true,
                Collections.emptyList());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums only apply to completed practical corrections");
    }

    @Test
    @DisplayName("Should throw AttemptNotFoundException when attempt does not exist")
    void shouldThrowWhenAttemptNotFound() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(90),
                "corr-9",
                1,
                null,
                Collections.emptyList());

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when challenge type mismatches")
    void shouldThrowWhenChallengeTypeMismatches() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(90),
                "corr-10",
                1,
                null,
                Collections.emptyList());

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Attempt does not belong to the event producer's challenge type");
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when minimums evaluated on MANUAL grading mode")
    void shouldThrowWhenMinimumsEvaluatedOnManualGradingMode() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(90),
                "corr-11",
                1,
                true,
                Collections.emptyList());

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .gradingMode(GradingMode.MANUAL)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(versions.findById(versionId)).thenReturn(Optional.of(version));

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums only apply to automatic practical grading");
    }

    @Test
    @DisplayName("Should throw IllegalStateException when eventId reused with different quality")
    void shouldThrowWhenEventIdReusedWithDifferentQuality() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(95),
                "corr-12",
                1,
                null,
                Collections.emptyList());

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .build();

        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                eventId,
                attemptId,
                AttemptFactTransitions.CORRECTED,
                true,
                "COMPLETED",
                BigDecimal.valueOf(70));

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(receipts.findById(eventId)).thenReturn(Optional.of(existingReceipt));

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Should throw IllegalStateException when uncorrelated correction supersedes pending")
    void shouldThrowWhenUncorrelatedCorrectionSupersedesPending() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED",
                BigDecimal.valueOf(90),
                "corr-13",
                1,
                null,
                Collections.emptyList());

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .build();

        PracticalAttemptEventReceiptEntity pendingReceipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(),
                attemptId,
                AttemptFactTransitions.CORRECTED,
                false,
                null,
                null);

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(receipts.findById(eventId)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(Collections.emptyList());
        when(receipts.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(List.of(pendingReceipt));

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("A correction without a run ID cannot supersede a pending correction");
    }

    @Test
    @DisplayName("Should throw IllegalStateException on completion failure when completion returns false")
    void shouldThrowWhenCompilationFailureReturnsFalse() {
        UUID eventId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        CorrectionFact fact = new CorrectionFact(
                AttemptFactTransitions.NO_COMPILE,
                null,
                "corr-14",
                1,
                null,
                Collections.emptyList());

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.SUBMITTED)
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(receipts.findById(eventId)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(Collections.emptyList());
        when(completion.completeCompilationFailure(attemptId, attempt.getCorrectionIdempotencyKey()))
                .thenReturn(false);

        assertThatThrownBy(() -> factTransitions.correctAttempt(
                eventId, attemptId, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Practical attempt already has an academic result");
    }
}
