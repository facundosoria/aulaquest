package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import java.time.Clock;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Comprehensive unit tests for {@link AttemptFactTransitions} verifying idempotency and out-of-order resilience. */
@ExtendWith(MockitoExtension.class)
class AttemptFactTransitionsTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID VERSION_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID EVENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID REPEATED_EVENT_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final String IDEMPOTENCY_KEY = "idem-key-theoretical-01";
    private static final Instant SUBMITTED_INSTANT = Instant.parse("2026-10-06T10:00:00Z");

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
    private AttemptCriterionScoreRepository criterionScores;
    @Mock
    private ProgressProjectionService progress;

    private AttemptFactTransitions transitions;
    private AttemptEntity theoreticalAttempt;

    @BeforeEach
    void setUp() {
        transitions = new AttemptFactTransitions(
                attempts, versions, challenges, receipts, resolutionDuration, completion, outbox, criterionScores);
        transitions.setProgress(progress);
        transitions.setClock(Clock.fixed(SUBMITTED_INSTANT, ZoneId.systemDefault()));

        theoreticalAttempt = new AttemptEntity();
        theoreticalAttempt.setId(ATTEMPT_ID);
        theoreticalAttempt.setChallengeId(CHALLENGE_ID);
        theoreticalAttempt.setChallengeVersionId(VERSION_ID);
        theoreticalAttempt.setCorrectionIdempotencyKey(IDEMPOTENCY_KEY);
        theoreticalAttempt.setStatus(AttemptStatus.STARTED);
        theoreticalAttempt.setStartedAt(LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()).minusMinutes(30));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1})
    void authoritativeTimeoutConfirmationClearsPendingAndReevaluatesLateness(int offsetSeconds) {
        LocalDateTime deadline = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
        theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
        theoreticalAttempt.setSubmittedAt(deadline);
        theoreticalAttempt.setExpiresAt(deadline);
        theoreticalAttempt.setFinalizationPending(true);
        theoreticalAttempt.setIsLate(true);
        LocalDateTime expected = offsetSeconds < 0 ? deadline.minusSeconds(1) : deadline;
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(VERSION_ID)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY).latePenaltyPercent(20).build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
        when(resolutionDuration.calculate(theoreticalAttempt.getStartedAt(), expected)).thenReturn(1800L);

        transitions.applyFinalization(EVENT_ID, ATTEMPT_ID,
                SUBMITTED_INSTANT.plusSeconds(offsetSeconds), ChallengeType.THEORETICAL);

        assertThat(theoreticalAttempt.getFinalizationPending()).isFalse();
        assertThat(theoreticalAttempt.getIsLate()).isEqualTo(offsetSeconds > 0);
        assertThat(theoreticalAttempt.getSubmittedAt()).isEqualTo(expected);
    }

    @Test
    void nonTerminalCorrectionDoesNotOccupyThePendingGradeSlot() {
        theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
        theoreticalAttempt.setFinalizationPending(true);
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("ERROR", null), ChallengeType.THEORETICAL);

        assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(theoreticalAttempt.getFinalizationPending()).isTrue();
        assertThat(theoreticalAttempt.getPracticalCorrectionReason()).isEqualTo("ERROR");
        ArgumentCaptor<PracticalAttemptEventReceiptEntity> receipt =
                ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
        verify(receipts).save(receipt.capture());
        assertThat(receipt.getValue().isProcessed()).isTrue();
        verify(completion, never()).process(any(), any());
    }

    @Nested
    @DisplayName("G09-HU18 Task #3828: Finalization Idempotency and Duplicates")
    class FinalizationIdempotencyTests {
        /** Verifies that when finalization arrives past due date under REJECT,
         * the attempt transitions to FAILED with EXPIRED closure reason,
         * saves aborted closure, updates progress, and records receipt.
         */
        @Test
        @DisplayName("Finalization past due date under REJECT policy closes attempt as EXPIRED without throwing")
        void lateFinalizationUnderRejectPolicyClosesAttemptAsExpired() {
            LocalDateTime submittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .dueDate(submittedTime.minusMinutes(5))
                    .latePolicy(LatePolicy.REJECT)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
            when(resolutionDuration.calculate(any(), any())).thenReturn(1500L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(theoreticalAttempt.getClosureReason()).isEqualTo(ClosureReason.EXPIRED.name());
            assertThat(theoreticalAttempt.getIsLate()).isTrue();
            assertThat(theoreticalAttempt.getResolutionDurationSeconds()).isEqualTo(1500L);
            verify(attempts).saveAndFlush(theoreticalAttempt);
            verify(outbox).cancelScheduledExpiration(ATTEMPT_ID);
            verify(outbox).saveAbortedClosure(
                    theoreticalAttempt, ClosureReason.EXPIRED.name(), ClosureCause.LATE_DELIVERY_REJECTED);
            verify(progress).updateOnAttemptClosed(any(), any(), any(), any());

            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().getEventId()).isEqualTo(EVENT_ID);
            assertThat(receiptCaptor.getValue().isProcessed()).isTrue();
            verify(outbox, never()).recordStatusChange(any(), any());
        }

        @Test
        @DisplayName("Finalization past personal timer (expiresAt) under REJECT policy closes attempt as EXPIRED when dueDate is null")
        void lateFinalizationPastPersonalTimerUnderRejectPolicyClosesAttemptAsExpiredEvenWhenDueDateIsNull() {
            LocalDateTime submittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
            theoreticalAttempt.setExpiresAt(submittedTime.minusMinutes(10));
            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .dueDate(null)
                    .latePolicy(LatePolicy.REJECT)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
            when(resolutionDuration.calculate(any(), any())).thenReturn(1500L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(theoreticalAttempt.getClosureReason()).isEqualTo(ClosureReason.EXPIRED.name());
            assertThat(theoreticalAttempt.getIsLate()).isTrue();
            verify(attempts).saveAndFlush(theoreticalAttempt);
            verify(outbox).cancelScheduledExpiration(ATTEMPT_ID);
            verify(outbox).saveAbortedClosure(
                    theoreticalAttempt, ClosureReason.EXPIRED.name(), ClosureCause.LATE_DELIVERY_REJECTED);
            verify(progress).updateOnAttemptClosed(any(), any(), any(), any());

            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("First finalization transitions STARTED attempt to SUBMITTED")
        void firstFinalizationTransitionsToSubmitted() {
            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1800L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
            assertThat(theoreticalAttempt.getResolutionDurationSeconds()).isEqualTo(1800L);
            verify(attempts).saveAndFlush(theoreticalAttempt);

            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().getEventId()).isEqualTo(EVENT_ID);
            assertThat(receiptCaptor.getValue().isProcessed()).isTrue();
        }

        @Test
        @DisplayName("Repeated finalization with identical event ID is a complete no-op")
        void duplicateFinalizationWithSameEventIdIsNoOp() {
            PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.FINALIZED, true, null, null);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            verify(attempts, never()).saveAndFlush(any());
            verify(receipts, never()).save(any());
            verify(outbox, never()).recordStatusChange(any(), any());
        }

        @Test
        @DisplayName("First finalization records ATTEMPT_STATUS_CHANGED with SUBMITTED status and producer type")
        void applyFinalizationRecordsStatusChange() {
            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1800L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
            verify(outbox).recordStatusChange(captor.capture(), eq(ChallengeType.THEORETICAL));
            assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        }

        @Test
        @DisplayName("Repeated finalization with new event ID but matching submittedAt saves receipt without modifying attempt")
        void duplicateFinalizationWithNewEventIdAndSameTimestampSavesReceipt() {
            LocalDateTime submittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
            theoreticalAttempt.setSubmittedAt(submittedTime);
            theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());

            transitions.applyFinalization(REPEATED_EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            verify(attempts, never()).saveAndFlush(any());
            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
            verify(outbox, never()).recordStatusChange(any(), any());
        }

        @Test
        @DisplayName("Finalization on previously auto-submitted attempt updates submittedAt and acknowledges receipt cleanly")
        void finalizationOnAutoSubmittedAttemptUpdatesSubmittedAtAndSavesReceiptWithoutException() {
            LocalDateTime autoSubmittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()).plusSeconds(10);
            theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
            theoreticalAttempt.setSubmittedAt(autoSubmittedTime);
            theoreticalAttempt.setIsLate(true);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1790L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
            LocalDateTime expectedSubmitted = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
            assertThat(theoreticalAttempt.getSubmittedAt()).isEqualTo(expectedSubmitted);
            assertThat(theoreticalAttempt.getResolutionDurationSeconds()).isEqualTo(1790L);
            verify(attempts).saveAndFlush(theoreticalAttempt);
            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("Finalization on auto-submitted attempt immediately triggers pending corrections")
        void finalizationOnAutoSubmittedAttemptImmediatelyTriggersPendingCorrections() {
            LocalDateTime autoSubmittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()).plusSeconds(15);
            theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
            theoreticalAttempt.setSubmittedAt(autoSubmittedTime);
            theoreticalAttempt.setIsLate(true);

            BigDecimal score = new BigDecimal("88.00");
            PracticalAttemptEventReceiptEntity pendingCorrection = new PracticalAttemptEventReceiptEntity(
                    UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1785L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false))
                    .thenReturn(List.of(pendingCorrection));
            when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(pendingCorrection.isProcessed()).isTrue();
            verify(completion).process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class));
            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("Reused event ID with different attempt throws IllegalStateException")
        void reusedEventIdWithDifferentAttemptFails() {
            UUID anotherAttempt = UUID.randomUUID();
            PracticalAttemptEventReceiptEntity mismatched = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, anotherAttempt, AttemptFactTransitions.FINALIZED, true, null, null);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(mismatched));

            assertThatThrownBy(() -> transitions.applyFinalization(
                    EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Practical event ID reused with different content");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #3828: Correction Idempotency and Duplicates")
    class CorrectionIdempotencyTests {
        @Test
        @DisplayName("First theoretical correction on SUBMITTED attempt triggers completion")
        void firstTheoreticalCorrectionTriggersCompletion() {
            theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
            BigDecimal score = new BigDecimal("88.50");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

            ArgumentCaptor<ResultadoCorreccionRequest> requestCaptor =
                    ArgumentCaptor.forClass(ResultadoCorreccionRequest.class);
            verify(completion).process(eq(ATTEMPT_ID), requestCaptor.capture());
            assertThat(requestCaptor.getValue().score()).isEqualTo(score);
            assertThat(requestCaptor.getValue().idempotencyKey()).isEqualTo(IDEMPOTENCY_KEY);

            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("Repeated correction with same event ID is a complete no-op")
        void duplicateCorrectionWithSameEventIdIsNoOp() {
            BigDecimal score = new BigDecimal("88.50");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);
            PracticalAttemptEventReceiptEntity existing = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existing));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

            verify(completion, never()).process(any(), any());
            verify(receipts, never()).save(any());
        }

        @Test
        @DisplayName("Semantic duplicate correction with new event ID records receipt without invoking completion again")
        void semanticDuplicateCorrectionWithNewEventIdDoesNotInvokeCompletionAgain() {
            BigDecimal score = new BigDecimal("88.50");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);
            PracticalAttemptEventReceiptEntity existingProcessed = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(existingProcessed));

            transitions.correctAttempt(REPEATED_EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

            verify(completion, never()).process(any(), any());
            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().getEventId()).isEqualTo(REPEATED_EVENT_ID);
            assertThat(receiptCaptor.getValue().isProcessed()).isTrue();
        }

        @Test
        @DisplayName("Reused event ID with conflicting quality score throws IllegalStateException")
        void reusedEventIdWithConflictingQualityScoreFails() {
            BigDecimal initialScore = new BigDecimal("70.00");
            BigDecimal conflictingScore = new BigDecimal("90.00");
            PracticalAttemptEventReceiptEntity initialReceipt = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", initialScore);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(initialReceipt));

            assertThatThrownBy(() -> transitions.correctAttempt(
                    EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", conflictingScore), ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Practical event ID reused with different content");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #3828: Out-of-Order Delivery (Grade before Finalization)")
    class OutOfOrderDeliveryTests {
        @Test
        @DisplayName("Correction arriving while attempt is STARTED is durably deferred as pending")
        void correctionBeforeFinalizationIsDeferred() {
            theoreticalAttempt.setStatus(AttemptStatus.STARTED);
            BigDecimal score = new BigDecimal("92.00");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

            verify(completion, never()).process(any(), any());
            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().isProcessed()).isFalse();
            assertThat(receiptCaptor.getValue().getQuality()).isEqualTo(score);
        }

        @Test
        @DisplayName("Subsequent finalization automatically applies the previously deferred correction")
        void finalizationAppliesDeferredCorrection() {
            BigDecimal score = new BigDecimal("92.00");
            PracticalAttemptEventReceiptEntity pendingCorrection = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1200L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pendingCorrection));
            when(completion.process(eq(ATTEMPT_ID), any())).thenReturn(true);

            transitions.applyFinalization(REPEATED_EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
            verify(completion).process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class));
            assertThat(pendingCorrection.isProcessed()).isTrue();
        }

        @Test
        @DisplayName("Multiple unhandled pending corrections without correlation throw IllegalStateException")
        void multiplePendingCorrectionsThrowException() {
            PracticalAttemptEventReceiptEntity pending1 = new PracticalAttemptEventReceiptEntity(
                    UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", new BigDecimal("70"));
            PracticalAttemptEventReceiptEntity pending2 = new PracticalAttemptEventReceiptEntity(
                    UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", new BigDecimal("80"));

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(resolutionDuration.calculate(any(), any())).thenReturn(1000L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pending1, pending2));

            assertThatThrownBy(() -> transitions.applyFinalization(
                    EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Multiple uncorrelated corrections require reconciliation");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #3828: Late Events Arriving After Closure / Expiration")
    class LateArrivalAfterClosureTests {
        @Test
        @DisplayName("Correction arriving after attempt EXPIRED (FAILED) is acknowledged without reopening attempt")
        void lateCorrectionAfterExpirationDoesNotReopenAttempt() {
            theoreticalAttempt.setStatus(AttemptStatus.FAILED);
            theoreticalAttempt.setClosureReason("EXPIRED");
            BigDecimal score = new BigDecimal("75.00");

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", score), ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(theoreticalAttempt.getClosureReason()).isEqualTo("EXPIRED");
            verify(completion, never()).process(any(), any());

            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().isProcessed()).isTrue();
        }

        @Test
        @DisplayName("Finalization arriving after attempt CANCELLED (FAILED) is acknowledged without modifying state")
        void lateFinalizationAfterCancellationDoesNotModifyState() {
            theoreticalAttempt.setStatus(AttemptStatus.FAILED);
            theoreticalAttempt.setClosureReason("CANCELLED");

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(theoreticalAttempt.getClosureReason()).isEqualTo("CANCELLED");
            verify(attempts, never()).saveAndFlush(any());

            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }
    }

    @Nested
    @DisplayName("Validation and Error Handling")
    class ValidationAndErrorTests {
        @Test
        @DisplayName("Event for mismatched challenge type fails with IllegalArgumentException")
        void mismatchedChallengeTypeFails() {
            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(false);

            assertThatThrownBy(() -> transitions.correctAttempt(
                    EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", new BigDecimal("80.00")), ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Attempt does not belong to the event producer's challenge type");
        }

        @Test
        @DisplayName("Attempt not found throws AttemptNotFoundException")
        void attemptNotFoundThrowsException() {
            UUID unknown = UUID.randomUUID();
            when(attempts.findByIdForUpdate(unknown)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> transitions.applyFinalization(
                    EVENT_ID, unknown, SUBMITTED_INSTANT, ChallengeType.THEORETICAL))
                    .isInstanceOf(AttemptNotFoundException.class);
        }

        @Test
        @DisplayName("Correction with score above 100 or negative throws IllegalArgumentException")
        void invalidScoreRangeThrowsException() {
            assertThatThrownBy(() -> transitions.correctAttempt(
                    EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", new BigDecimal("105.00")), ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalArgumentException.class);

            assertThatThrownBy(() -> transitions.correctAttempt(
                    EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", new BigDecimal("-5.00")), ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Correction with more than 2 decimal places throws IllegalArgumentException")
        void invalidScoreScaleThrowsException() {
            assertThatThrownBy(() -> transitions.correctAttempt(
                    EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", new BigDecimal("85.123")), ChallengeType.THEORETICAL))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Non-completed correction with reason updates practicalCorrectionReason without completion")
        void nonCompletedCorrectionUpdatesReasonOnly() {
            theoreticalAttempt.setStatus(AttemptStatus.SUBMITTED);
            CorrectionFact fact = new CorrectionFact("MANUAL_TEACHER_REVIEW_PENDING", null);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(theoreticalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

            assertThat(theoreticalAttempt.getPracticalCorrectionReason()).isEqualTo("MANUAL_TEACHER_REVIEW_PENDING");
            verify(attempts).save(theoreticalAttempt);
            verify(completion, never()).process(any(), any());
        }
    }

    @Nested
    @DisplayName("G09-HU20: Topic 05 (Practical) Finalization and Correction Idempotency")
    class PracticalFactTransitionsIdempotencyTests {
        private AttemptEntity practicalAttempt;

        @BeforeEach
        void initPracticalAttempt() {
            practicalAttempt = new AttemptEntity();
            practicalAttempt.setId(ATTEMPT_ID);
            practicalAttempt.setChallengeId(CHALLENGE_ID);
            practicalAttempt.setChallengeVersionId(VERSION_ID);
            practicalAttempt.setCorrectionIdempotencyKey(IDEMPOTENCY_KEY);
            practicalAttempt.setStatus(AttemptStatus.STARTED);
            practicalAttempt.setStartedAt(
                    LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()).minusMinutes(30));
        }

        @Test
        @DisplayName("Repeated practical finalization with same event ID is a complete no-op")
        void duplicatePracticalFinalizationWithSameEventIdIsNoOp() {
            PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.FINALIZED, true, null, null);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(practicalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.PRACTICAL);

            verify(attempts, never()).saveAndFlush(any());
            verify(receipts, never()).save(any());
        }

        @Test
        @DisplayName("Repeated practical finalization with new event ID saves receipt without modifying attempt")
        void duplicatePracticalFinalizationWithNewEventIdAndSameTimestampSavesReceipt() {
            LocalDateTime submittedTime = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
            practicalAttempt.setSubmittedAt(submittedTime);
            practicalAttempt.setStatus(AttemptStatus.SUBMITTED);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(practicalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());

            transitions.applyFinalization(REPEATED_EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.PRACTICAL);

            verify(attempts, never()).saveAndFlush(any());
            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("Repeated practical correction with same event ID is a complete no-op")
        void duplicatePracticalCorrectionWithSameEventIdIsNoOp() {
            BigDecimal score = new BigDecimal("85.00");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);
            PracticalAttemptEventReceiptEntity existing = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(practicalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existing));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

            verify(completion, never()).process(any(), any());
            verify(receipts, never()).save(any());
        }

        @Test
        @DisplayName("Semantic duplicate practical correction with new event ID does not invoke completion again")
        void semanticDuplicatePracticalCorrectionWithNewEventIdDoesNotInvokeCompletionAgain() {
            BigDecimal score = new BigDecimal("85.00");
            CorrectionFact fact = new CorrectionFact("COMPLETED", score);
            PracticalAttemptEventReceiptEntity existingProcessed = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", score);

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(practicalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(existingProcessed));

            transitions.correctAttempt(REPEATED_EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

            verify(completion, never()).process(any(), any());
            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receiptCaptor =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receiptCaptor.capture());
            assertThat(receiptCaptor.getValue().getEventId()).isEqualTo(REPEATED_EVENT_ID);
            assertThat(receiptCaptor.getValue().isProcessed()).isTrue();
        }

        @Test
        @DisplayName("Authoritative finalization on auto-submitted attempt re-evaluates isLate fairly based on commit time")
        void authoritativeFinalizationOnAutoSubmittedAttemptReevaluatesIsLateFairly() {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime dueDate = now.plusHours(2);
            LocalDateTime expiresAt = now.plusHours(1);
            Instant commitInstant = now.minusMinutes(10).atZone(ZoneId.systemDefault()).toInstant();

            AttemptEntity autoSubmitted = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(ATTEMPT_ID)
                    .challengeId(CHALLENGE_ID)
                    .challengeVersionId(VERSION_ID)
                    .status(AttemptStatus.SUBMITTED)
                    .startedAt(now.minusMinutes(30))
                    .submittedAt(now)
                    .expiresAt(expiresAt)
                    .isLate(true)
                    .build();

            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .dueDate(dueDate)
                    .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(autoSubmitted));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
            when(resolutionDuration.calculate(any(), any())).thenReturn(1200L);
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

            transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, commitInstant, ChallengeType.PRACTICAL);

            assertThat(autoSubmitted.getIsLate()).isFalse();
            assertThat(autoSubmitted.getResolutionDurationSeconds()).isEqualTo(1200L);
            verify(attempts).saveAndFlush(autoSubmitted);
        }
    }

    @Nested
    @DisplayName("M3: practical rubric breakdown intake")
    class RubricBreakdownIntakeTests {
        private AttemptEntity practicalAttempt;
        private final List<CriterionScore> criteria = List.of(
                new CriterionScore("functional_correctness", "Funciona", new BigDecimal("70.00"),
                        new BigDecimal("90"), "Pruebas automaticas de tu codigo.", CriterionSource.DETERMINISTIC,
                        new BigDecimal("70.00"), false, new BigDecimal("60"), Boolean.TRUE,
                        "7 de 14 casos fallan.", null, null),
                new CriterionScore("code_quality", "Calidad",
                        new BigDecimal("30.00"), new BigDecimal("65")));

        @BeforeEach
        void initPracticalAttempt() {
            practicalAttempt = new AttemptEntity();
            practicalAttempt.setId(ATTEMPT_ID);
            practicalAttempt.setChallengeId(CHALLENGE_ID);
            practicalAttempt.setChallengeVersionId(VERSION_ID);
            practicalAttempt.setCorrectionIdempotencyKey(IDEMPOTENCY_KEY);
            practicalAttempt.setStatus(AttemptStatus.SUBMITTED);
            practicalAttempt.setStartedAt(
                    LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()).minusMinutes(30));
            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(practicalAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
        }

        @Test
        @DisplayName("An accepted correction stores its exact breakdown once")
        void acceptedCorrectionStoresTheBreakdown() {
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);
            when(criterionScores.existsByAttemptId(ATTEMPT_ID)).thenReturn(false);

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Iterable<AttemptCriterionScoreEntity>> rows =
                    ArgumentCaptor.forClass(Iterable.class);
            verify(criterionScores).saveAll(rows.capture());
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getCriterionId)
                    .containsExactly("functional_correctness", "code_quality");
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getContribution)
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("63.00"), new BigDecimal("19.50"));
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getCreatedAt)
                    .containsOnly(LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault()));
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getDescription)
                    .containsExactly("Pruebas automaticas de tu codigo.", null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getSource)
                    .containsExactly(CriterionSource.DETERMINISTIC, null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getEffectiveWeight)
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("70.00"), null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getNotApplicable)
                    .containsOnly(false);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getMinimumMet)
                    .containsExactly(Boolean.TRUE, null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getFeedback)
                    .containsExactly("7 de 14 casos fallan.", null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getScoringGuidance)
                    .containsExactly(null, null);
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getFeedbackLanguage)
                    .containsExactly(null, null);
        }

        @Test
        @DisplayName("Persists scoring_guidance and feedback_language and leaves legacy rows null")
        void persistsGuidanceAndLanguage() {
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);
            when(criterionScores.existsByAttemptId(ATTEMPT_ID)).thenReturn(false);
            List<CriterionScore> guidedCriteria = List.of(
                    new CriterionScore("clarity", "Claridad", new BigDecimal("100"), new BigDecimal("80"),
                            "Explicacion", CriterionSource.NON_DETERMINISTIC, new BigDecimal("100"), false,
                            null, null, "Buen codigo.", "Evalua nombres claros.", "pt"));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("80.00"), null, guidedCriteria),
                    ChallengeType.PRACTICAL);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Iterable<AttemptCriterionScoreEntity>> rows =
                    ArgumentCaptor.forClass(Iterable.class);
            verify(criterionScores).saveAll(rows.capture());
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getScoringGuidance)
                    .containsExactly("Evalua nombres claros.");
            assertThat(rows.getValue())
                    .extracting(AttemptCriterionScoreEntity::getFeedbackLanguage)
                    .containsExactly("pt");
        }

        @Test
        @DisplayName("A deferred correction stores the breakdown with its pending receipt")
        void deferredCorrectionStoresTheBreakdown() {
            practicalAttempt.setStatus(AttemptStatus.STARTED);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());
            when(criterionScores.existsByAttemptId(ATTEMPT_ID)).thenReturn(false);

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            verify(criterionScores).saveAll(any());
            ArgumentCaptor<PracticalAttemptEventReceiptEntity> receipt =
                    ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
            verify(receipts).save(receipt.capture());
            assertThat(receipt.getValue().isProcessed()).isFalse();
            verify(completion, never()).process(any(), any());
        }

        @Test
        @DisplayName("A replayed event never stores a second breakdown")
        void replayedEventNeverStoresABreakdown() {
            PracticalAttemptEventReceiptEntity existing = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED",
                    new BigDecimal("82.50"));
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existing));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            verify(criterionScores, never()).saveAll(any());
            verify(completion, never()).process(any(), any());
        }

        @Test
        @DisplayName("The same grade under another identity never backfills the breakdown")
        void sameGradeUnderAnotherIdentityNeverStoresABreakdown() {
            PracticalAttemptEventReceiptEntity processed = new PracticalAttemptEventReceiptEntity(
                    EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED",
                    new BigDecimal("82.50"));
            when(receipts.findById(REPEATED_EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(processed));

            transitions.correctAttempt(REPEATED_EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            verify(criterionScores, never()).saveAll(any());
            verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        }

        @Test
        @DisplayName("A late correction without a recorded result stores no breakdown")
        void lateCorrectionWithoutResultStoresNoBreakdown() {
            practicalAttempt.setStatus(AttemptStatus.FAILED);
            practicalAttempt.setClosureReason(ClosureReason.EXPIRED.name());
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("82.50")))
                    .thenReturn(false);

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            verify(criterionScores, never()).saveAll(any());
            verify(criterionScores, never()).deleteAll(any());
        }

        @Test
        @DisplayName("A late correction for a cancelled attempt is ignored and stores no breakdown")
        void lateCorrectionForCancelledAttemptStoresNoBreakdown() {
            practicalAttempt.setStatus(AttemptStatus.FAILED);
            practicalAttempt.setClosureReason(ClosureReason.CANCELLED.name());
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50"), null, criteria),
                    ChallengeType.PRACTICAL);

            verify(completion, never()).recordPartialResultForClosedAttempt(any(), any());
            verify(criterionScores, never()).saveAll(any());
            verify(criterionScores, never()).deleteAll(any());
        }

        @Test
        @DisplayName("A stale deferred breakdown is cleared when a different accepted grade wins")
        void staleBreakdownIsClearedWhenAnotherGradeWins() {
            practicalAttempt.setStatus(AttemptStatus.FAILED);
            practicalAttempt.setClosureReason(ClosureReason.EXPIRED.name());
            AttemptCriterionScoreEntity stale = AttemptCriterionScoreEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(ATTEMPT_ID)
                    .criterionId("stale")
                    .weight(new BigDecimal("100.00"))
                    .score(new BigDecimal("90"))
                    .contribution(new BigDecimal("90.00"))
                    .createdAt(LocalDateTime.now())
                    .build();
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("70.00")))
                    .thenReturn(true);
            when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(stale));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("70.00"), null, List.of()),
                    ChallengeType.PRACTICAL);

            verify(criterionScores).deleteAll(List.of(stale));
            verify(criterionScores, never()).saveAll(any());
        }

        @Test
        @DisplayName("A deferred breakdown that matches the accepted grade stays")
        void matchingBreakdownIsKept() {
            practicalAttempt.setStatus(AttemptStatus.FAILED);
            practicalAttempt.setClosureReason(ClosureReason.EXPIRED.name());
            AttemptCriterionScoreEntity stored = AttemptCriterionScoreEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(ATTEMPT_ID)
                    .criterionId("stale")
                    .weight(new BigDecimal("100.00"))
                    .score(new BigDecimal("90"))
                    .contribution(new BigDecimal("90.00"))
                    .createdAt(LocalDateTime.now())
                    .build();
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("90.00")))
                    .thenReturn(true);
            when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(stored));

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("90.00"), null, List.of()),
                    ChallengeType.PRACTICAL);

            verify(criterionScores, never()).deleteAll(any());
            verify(criterionScores, never()).saveAll(any());
        }

        @Test
        @DisplayName("A correction without a breakdown never touches the repository")
        void correctionWithoutBreakdownSkipsPersistence() {
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
            when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID,
                    new CorrectionFact("COMPLETED", new BigDecimal("82.50")), ChallengeType.PRACTICAL);

            verifyNoInteractions(criterionScores);
        }
    }

    @Nested
    @DisplayName("Late Correction Fact Tests")
    class LateCorrectionTests {
        @Test
        @DisplayName("Late correction saves required minimums before recording partial result")
        void lateCorrectionSavesRequiredMinimumsBeforeRecordingPartialResult() {
            AttemptEntity failedAttempt = AttemptEntity.builder()
                    .id(ATTEMPT_ID)
                    .challengeId(CHALLENGE_ID)
                    .challengeVersionId(VERSION_ID)
                    .status(AttemptStatus.FAILED)
                    .closureReason("EXPIRED")
                    .build();

            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(failedAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
            when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("80.00"))).thenReturn(true);

            CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("80.00"), "corr-99", 1, true);
            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

            assertThat(failedAttempt.getRequiredMinimumsMet()).isTrue();
            verify(attempts).saveAndFlush(failedAttempt);
            verify(completion).recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("80.00"));
            assertThat(failedAttempt.getCorrectionId()).isEqualTo("corr-99");
        }

        @Test
        @DisplayName("Late correction ignores required minimums and partial result when attempt was cancelled")
        void lateCorrectionIgnoresRequiredMinimumsWhenAttemptWasCancelled() {
            AttemptEntity failedAttempt = AttemptEntity.builder()
                    .id(ATTEMPT_ID)
                    .challengeId(CHALLENGE_ID)
                    .challengeVersionId(VERSION_ID)
                    .status(AttemptStatus.FAILED)
                    .closureReason("CANCELLED")
                    .build();

            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(failedAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));

            CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("75.00"), "corr-100", 1, false);
            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

            assertThat(failedAttempt.getRequiredMinimumsMet()).isNull();
            verify(attempts, never()).saveAndFlush(failedAttempt);
            verify(completion, never()).recordPartialResultForClosedAttempt(any(), any());
            assertThat(failedAttempt.getCorrectionId()).isNull();
        }

        @Test
        @DisplayName("Late correction preserves missing required minimums on expired attempt without overwriting existing value")
        void lateCorrectionPreservesRequiredMinimumsWhenPartialResultAlreadyExists() {
            AttemptEntity failedAttempt = AttemptEntity.builder()
                    .id(ATTEMPT_ID)
                    .challengeId(CHALLENGE_ID)
                    .challengeVersionId(VERSION_ID)
                    .status(AttemptStatus.FAILED)
                    .closureReason("EXPIRED")
                    .build();

            ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                    .id(VERSION_ID)
                    .build();

            when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(failedAttempt));
            when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.PRACTICAL)).thenReturn(true);
            when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
            when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
            when(completion.recordPartialResultForClosedAttempt(ATTEMPT_ID, new BigDecimal("80.00"))).thenReturn(false);

            CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("80.00"), "corr-101", 1, true);
            transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.PRACTICAL);

            assertThat(failedAttempt.getRequiredMinimumsMet()).isTrue();
            verify(attempts).saveAndFlush(failedAttempt);
            assertThat(failedAttempt.getCorrectionId()).isNull();
        }
    }
}
