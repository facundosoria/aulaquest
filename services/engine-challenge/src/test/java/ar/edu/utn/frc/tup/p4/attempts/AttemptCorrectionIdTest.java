package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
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
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Verifies the Tema 05 correction reference kept with the attempt result (#316). */
@ExtendWith(MockitoExtension.class)
class AttemptCorrectionIdTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID VERSION_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID EVENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID SECOND_EVENT_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final String IDEMPOTENCY_KEY = "idem-key-practical-01";
    private static final Instant NOW = Instant.parse("2026-10-18T10:00:00Z");
    private static final BigDecimal SCORE = new BigDecimal("84.50");
    private static final String FIRST = "corr-1";
    private static final String SECOND = "corr-2";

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
    private AttemptClosureOutbox outbox;
    @Mock
    private ProgressProjectionService progress;

    @Mock
    private AttemptCriterionScoreRepository criterionScores;

    private AttemptFactTransitions transitions;
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        transitions = new AttemptFactTransitions(
                attempts, versions, challenges, receipts, resolutionDuration, completion, outbox, criterionScores);
        transitions.setProgress(progress);
        transitions.setClock(Clock.fixed(NOW, ZoneId.systemDefault()));

        attempt = new AttemptEntity();
        attempt.setId(ATTEMPT_ID);
        attempt.setChallengeId(CHALLENGE_ID);
        attempt.setChallengeVersionId(VERSION_ID);
        attempt.setCorrectionIdempotencyKey(IDEMPOTENCY_KEY);
        attempt.setStatus(AttemptStatus.SUBMITTED);
        attempt.setStartedAt(LocalDateTime.ofInstant(NOW, ZoneId.systemDefault()).minusMinutes(40));
    }

    private void lockedPracticalAttempt() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
    }

    private void freshEvent(UUID eventId) {
        when(receipts.findById(eventId)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
    }

    private PracticalAttemptEventReceiptEntity savedReceipt() {
        ArgumentCaptor<PracticalAttemptEventReceiptEntity> captor =
                ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
        verify(receipts).save(captor.capture());
        return captor.getValue();
    }

    // --- Written once with the result --------------------------------------------------------

    @Test
    void aCompletedCorrectionKeepsItsReferenceWithTheResult() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        verify(attempts).save(attempt);
    }

    @Test
    void aCompilationFailureKeepsItsReference() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.completeCompilationFailure(ATTEMPT_ID, IDEMPOTENCY_KEY)).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("NO_COMPILE", null, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
    }

    @Test
    void aCorrectionThatNeedsAProfessorKeepsTheReferenceOfItsTechnicalFeedback() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("MANUAL_REVIEW", null, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getPracticalCorrectionReason()).isEqualTo("MANUAL_REVIEW");
        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        verify(completion, never()).process(any(), any());
    }

    @Test
    void aCorrectionWithoutReferenceStoresNothing() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isNull();
        verify(attempts, never()).save(attempt);
    }

    @Test
    void aBlankReferenceIsTreatedAsAbsent() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, "   "),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isNull();
    }

    @Test
    void theProcessedReceiptCarriesTheReference() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        PracticalAttemptEventReceiptEntity receipt = savedReceipt();
        assertThat(receipt.isProcessed()).isTrue();
        assertThat(receipt.getCorrectionId()).isEqualTo(FIRST);
    }

    // --- Never replaced ----------------------------------------------------------------------

    @Test
    void aCorrectionThatCannotRecordAResultLeavesNoReference() {
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(false);

        assertThatThrownBy(() -> transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", SCORE, FIRST), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempt.getCorrectionId()).isNull();
    }

    @Test
    void aRecorrectionOfAClosedAttemptKeepsTheFirstReference() {
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCorrectionId(FIRST);
        lockedPracticalAttempt();
        freshEvent(SECOND_EVENT_ID);

        assertThatThrownBy(() -> transitions.correctAttempt(SECOND_EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("99.00"), SECOND), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
    }

    @Test
    void aLaterCorrectionOfAnAttemptAwaitingTheProfessorKeepsTheFirstReference() {
        attempt.setCorrectionId(FIRST);
        lockedPracticalAttempt();
        freshEvent(SECOND_EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(SECOND_EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, SECOND),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        verify(attempts, never()).save(attempt);
    }

    @Test
    void aDuplicatedEventChangesNothing() {
        attempt.setCorrectionId(FIRST);
        lockedPracticalAttempt();
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(new PracticalAttemptEventReceiptEntity(
                EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", SCORE, FIRST)));

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        verify(completion, never()).process(any(), any());
        verify(receipts, never()).save(any());
    }

    @Test
    void aSemanticDuplicateWithAnotherReferenceKeepsTheFirstOne() {
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCorrectionId(FIRST);
        lockedPracticalAttempt();
        when(receipts.findById(SECOND_EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(
                new PracticalAttemptEventReceiptEntity(
                        EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", SCORE, FIRST)));

        transitions.correctAttempt(SECOND_EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, SECOND),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        verify(completion, never()).process(any(), any());
    }

    // --- Deferred and late corrections -------------------------------------------------------

    @Test
    void aCorrectionBeforeTheSubmissionKeepsItsReferenceInThePendingReceipt() {
        attempt.setStatus(AttemptStatus.STARTED);
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        PracticalAttemptEventReceiptEntity receipt = savedReceipt();
        assertThat(receipt.isProcessed()).isFalse();
        assertThat(receipt.getCorrectionId()).isEqualTo(FIRST);
        assertThat(attempt.getCorrectionId()).isNull();
    }

    @Test
    void theSubmissionAppliesTheDeferredReference() {
        attempt.setStatus(AttemptStatus.STARTED);
        PracticalAttemptEventReceiptEntity pending = new PracticalAttemptEventReceiptEntity(
                EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", SCORE, FIRST);
        lockedPracticalAttempt();
        when(receipts.findById(SECOND_EVENT_ID)).thenReturn(Optional.empty());
        when(resolutionDuration.calculate(any(), any())).thenReturn(1200L);
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pending));
        when(completion.process(eq(ATTEMPT_ID), any())).thenReturn(true);

        transitions.applyFinalization(SECOND_EVENT_ID, ATTEMPT_ID, NOW, ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
        assertThat(pending.isProcessed()).isTrue();
    }

    @Test
    void aLateCorrectionThatRecordsAPartialResultKeepsItsReference() {
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setClosureReason("EXPIRED");
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, SCORE)).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getCorrectionId()).isEqualTo(FIRST);
    }

    @Test
    void aLateCorrectionWithoutPartialResultLeavesNoReference() {
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setClosureReason("EXPIRED");
        lockedPracticalAttempt();
        freshEvent(EVENT_ID);
        when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, SCORE)).thenReturn(false);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE, FIRST),
                ChallengeType.PRACTICAL);

        assertThat(attempt.getCorrectionId()).isNull();
    }

    @Test
    void theoreticalCorrectionsKeepNoReference() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        freshEvent(EVENT_ID);
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", SCORE),
                ChallengeType.THEORETICAL);

        assertThat(attempt.getCorrectionId()).isNull();
    }
}
