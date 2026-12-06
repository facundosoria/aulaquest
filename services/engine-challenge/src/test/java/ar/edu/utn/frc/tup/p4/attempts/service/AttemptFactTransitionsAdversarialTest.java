package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Adversarial, desynchronization, and boundary tests for
 * {@link AttemptFactTransitions}.
 * Validates replay fraud, event collisions, late delivery, and invalid states.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptFactTransitionsAdversarialTest {

    private static final UUID ATTEMPT_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID =
            UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID VERSION_ID =
            UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID EVENT_ID =
            UUID.fromString("44444444-4444-4444-4444-444444444444");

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

    @Mock
    private ProgressProjectionService progress;

    private AttemptFactTransitions service;
    private AttemptEntity attemptEntity;
    private ChallengeVersionEntity versionEntity;

    @BeforeEach
    void setUp() {
        service = new AttemptFactTransitions(
                attempts,
                versions,
                challenges,
                receipts,
                resolutionDuration,
                completion,
                closures,
                criterionScores);
        service.setProgress(progress);
        service.setClock(Clock.fixed(Instant.parse("2026-10-27T10:00:00Z"), ZoneId.systemDefault()));

        attemptEntity = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(AttemptStatus.STARTED)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .startedAt(LocalDateTime.of(2026, 10, 27, 9, 0))
                .expiresAt(LocalDateTime.of(2026, 10, 27, 11, 0))
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .build();

        versionEntity = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .versionNumber(1)
                .dueDate(LocalDateTime.of(2026, 10, 27, 12, 0))
                .gradingMode(GradingMode.AUTOMATIC)
                .build();

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(versionEntity));
    }

    @Test
    @DisplayName("correctAttempt throws when attempt does not belong to producer challenge type")
    void correctAttemptThrowsWhenTypeMismatch() {
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(false);

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(80), "corr-1", 1, null);

        assertThatThrownBy(() -> service.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("producer's challenge type");
    }

    @Test
    @DisplayName("correctAttempt throws when required minimums given for non-practical challenge")
    void correctAttemptThrowsWhenMinimumsForTheoretical() {
        CorrectionFact fact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(80), "corr-1", 1, true);

        assertThatThrownBy(() -> service.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums only apply to completed practical corrections");
    }

    @Test
    @DisplayName("correctAttempt throws when minimums used under MANUAL grading mode")
    void correctAttemptThrowsWhenMinimumsUnderManualGrading() {
        ChallengeVersionEntity manualVersion = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .versionNumber(1)
                .gradingMode(GradingMode.MANUAL)
                .build();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(manualVersion));

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(80), "corr-1", 1, true);

        assertThatThrownBy(() -> service.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Required minimums only apply to automatic practical grading");
    }

    @Test
    @DisplayName("correctAttempt detects reused eventId with contradictory score")
    void correctAttemptDetectsEventIdReusedWithDifferentScore() {
        PracticalAttemptEventReceiptEntity existingReceipt =
                new PracticalAttemptEventReceiptEntity(
                        EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED,
                        true, "COMPLETED", BigDecimal.valueOf(90), "corr-1", null);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

        CorrectionFact conflictingFact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(70), "corr-1", 1, null);

        assertThatThrownBy(() -> service.correctAttempt(
                EVENT_ID, ATTEMPT_ID, conflictingFact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("correctAttempt detects duplicate processed receipt with conflicting minimums constraint")
    void correctAttemptDetectsProcessedDuplicateWithConflictingMinimums() {
        PracticalAttemptEventReceiptEntity processedReceipt =
                new PracticalAttemptEventReceiptEntity(
                        UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED,
                        true, "COMPLETED", BigDecimal.valueOf(85), "corr-old", true);

        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true))
                .thenReturn(List.of(processedReceipt));

        CorrectionFact conflictingFact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(85), "corr-new", 1, false);

        assertThatThrownBy(() -> service.correctAttempt(
                EVENT_ID, ATTEMPT_ID, conflictingFact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Original correction minimum constraint cannot be replaced");
    }

    @Test
    @DisplayName("correctAttempt refuses multiple pending corrections awaiting submission")
    void correctAttemptRefusesMultiplePendingCorrections() {
        attemptEntity.setStatus(AttemptStatus.STARTED);

        PracticalAttemptEventReceiptEntity pendingReceipt =
                new PracticalAttemptEventReceiptEntity(
                        UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED,
                        false, "COMPLETED", BigDecimal.valueOf(80), "corr-1", null);

        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false))
                .thenReturn(List.of(pendingReceipt));

        CorrectionFact incomingFact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(85), "corr-2", 1, null);

        assertThatThrownBy(() -> service.correctAttempt(
                EVENT_ID, ATTEMPT_ID, incomingFact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("A correction without a run ID cannot supersede");
    }

    @Test
    @DisplayName("applyFinalization throws when attempt is in non-submittable status like COMPLETED")
    void applyFinalizationThrowsWhenAttemptAlreadyCompleted() {
        attemptEntity.setStatus(AttemptStatus.COMPLETED);

        Instant submittedAt = Instant.parse("2026-10-27T09:30:00Z");

        assertThatThrownBy(() -> service.applyFinalization(
                EVENT_ID, ATTEMPT_ID, submittedAt, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Attempt is not open for submission");
    }

    @Test
    @DisplayName("applyFinalization on FAILED attempt acknowledges receipt without reopening")
    void applyFinalizationOnFailedAttemptAcknowledgesWithoutReopening() {
        attemptEntity.setStatus(AttemptStatus.FAILED);
        attemptEntity.setClosureReason(ClosureReason.EXPIRED.name());

        Instant submittedAt = Instant.parse("2026-10-27T09:30:00Z");

        service.applyFinalization(EVENT_ID, ATTEMPT_ID, submittedAt, ChallengeType.PRACTICAL);

        assertThat(attemptEntity.getStatus()).isEqualTo(AttemptStatus.FAILED);
        verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        verify(attempts, never()).saveAndFlush(attemptEntity);
    }

    @Test
    @DisplayName("correctAttempt on closed attempt does not record partial result if reason is not EXPIRED")
    void correctAttemptOnClosedNonExpiredAttemptIgnoresPartialResult() {
        attemptEntity.setStatus(AttemptStatus.FAILED);
        attemptEntity.setClosureReason(ClosureReason.CANCELLED.name());

        CorrectionFact fact = new CorrectionFact(
                "COMPLETED", BigDecimal.valueOf(75), "corr-1", 1, null);

        service.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

        verify(completion, never()).recordPartialResultForClosedAttempt(any(), any());
    }

    @Test
    @DisplayName("applyCorrection with NO_COMPILE throws if attempt already has an academic result")
    void applyCorrectionWithNoCompileThrowsIfAlreadyHasResult() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        when(completion.completeCompilationFailure(eq(ATTEMPT_ID), any())).thenReturn(false);

        CorrectionFact fact = new CorrectionFact(
                AttemptFactTransitions.NO_COMPILE, null, "corr-1", 1, null);

        assertThatThrownBy(() -> service.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already has an academic result");
    }

    @Test
    @DisplayName("applyCorrection stores practicalCorrectionReason when status is manual review needed")
    void applyCorrectionStoresPracticalCorrectionReasonWhenManualReviewNeeded() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);

        CorrectionFact fact = new CorrectionFact(
                "MANUAL_REVIEW_NEEDED", null, "corr-manual", 1, null);

        service.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

        assertThat(attemptEntity.getPracticalCorrectionReason()).isEqualTo("MANUAL_REVIEW_NEEDED");
        verify(attempts, org.mockito.Mockito.atLeastOnce()).save(any(AttemptEntity.class));
    }
}
