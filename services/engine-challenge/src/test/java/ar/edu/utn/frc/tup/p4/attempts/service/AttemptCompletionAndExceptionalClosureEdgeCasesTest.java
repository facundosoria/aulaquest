package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
 * Isolated unit tests for unhappy paths, edge cases, and resilience in
 * {@link AttemptCompletionService} and {@link AttemptExceptionalClosure}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptCompletionAndExceptionalClosureEdgeCasesTest {

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final String IDEMPOTENCY_KEY = "idem-key-12345";
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-27T10:00:00Z");

    @Mock
    private AttemptRepository attemptRepo;

    @Mock
    private AttemptResultRepository resultRepo;

    @Mock
    private ChallengeVersionRepository versionRepo;

    @Mock
    private ChallengeRepository challengeRepo;

    @Mock
    private AttemptClosureOutbox closureOutbox;

    @Mock
    private ProgressProjectionService progressService;

    @Mock
    private AttemptOutcomeCalculator outcomeCalculator;

    @Mock
    private RewardSnapshotReader snapshots;

    @Mock
    private AttemptRewardFinalizer aiFinalizer;

    @Mock
    private PracticalAttemptEventReceiptRepository receiptRepo;

    @Mock
    private AttemptExperienceBreakdownStore experienceBreakdowns;

    private Clock fixedClock;
    private AttemptCompletionService completionService;
    private AttemptExceptionalClosure exceptionalClosure;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

        completionService = new AttemptCompletionService(
                attemptRepo,
                resultRepo,
                versionRepo,
                challengeRepo,
                closureOutbox,
                progressService,
                outcomeCalculator,
                snapshots,
                aiFinalizer,
                receiptRepo,
                experienceBreakdowns,
                fixedClock,
                mock(StreakService.class),
                new AttemptAiWaitProperties(),
                new AttemptRewardEligibility(attemptRepo, mock(StreakScopeLock.class)));

        exceptionalClosure = new AttemptExceptionalClosure(
                attemptRepo,
                closureOutbox,
                progressService,
                fixedClock);
    }

    @Test
    @DisplayName("deferIfAwaitingFinalization throws when attempt is not found")
    void deferThrowsWhenAttemptNotFound() {
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());
        ResultadoCorreccionRequest req = new ResultadoCorreccionRequest(
                BigDecimal.TEN, null, IDEMPOTENCY_KEY, null);

        assertThatThrownBy(() -> completionService.deferIfAwaitingFinalization(ATTEMPT_ID, req))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("deferIfAwaitingFinalization throws when idempotency key mismatches")
    void deferThrowsWhenKeyMismatches() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .correctionIdempotencyKey("expected-key")
                .status(AttemptStatus.STARTED)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        ResultadoCorreccionRequest req = new ResultadoCorreccionRequest(
                BigDecimal.TEN, null, "different-key", null);

        assertThatThrownBy(() -> completionService.deferIfAwaitingFinalization(ATTEMPT_ID, req))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("Correction idempotency key does not match");
    }

    @Test
    @DisplayName("deferIfAwaitingFinalization returns false for duplicate stored result")
    void deferReturnsFalseForMatchingStoredResult() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .status(AttemptStatus.COMPLETED)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        AttemptResultEntity storedResult = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .idempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(resultRepo.findFirstByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(storedResult));

        ResultadoCorreccionRequest req = new ResultadoCorreccionRequest(
                BigDecimal.TEN, null, IDEMPOTENCY_KEY, null);

        boolean deferred = completionService.deferIfAwaitingFinalization(ATTEMPT_ID, req);

        assertThat(deferred).isFalse();
    }

    @Test
    @DisplayName("deferIfAwaitingFinalization throws when result exists with different key")
    void deferThrowsWhenResultHasDifferentKey() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .status(AttemptStatus.COMPLETED)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        AttemptResultEntity storedResult = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .idempotencyKey("stored-prior-key")
                .build();
        when(resultRepo.findFirstByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(storedResult));

        ResultadoCorreccionRequest req = new ResultadoCorreccionRequest(
                BigDecimal.TEN, null, IDEMPOTENCY_KEY, null);

        assertThatThrownBy(() -> completionService.deferIfAwaitingFinalization(ATTEMPT_ID, req))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("already has a registered result");
    }

    @Test
    @DisplayName("deferIfAwaitingFinalization returns false when attempt is in terminal status")
    void deferReturnsFalseForTerminalAttempt() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .status(AttemptStatus.FAILED)
                .finalizationPending(false)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(resultRepo.findFirstByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        ResultadoCorreccionRequest req = new ResultadoCorreccionRequest(
                BigDecimal.TEN, null, IDEMPOTENCY_KEY, null);

        boolean deferred = completionService.deferIfAwaitingFinalization(ATTEMPT_ID, req);

        assertThat(deferred).isFalse();
    }

    @Test
    @DisplayName("recordPartialResult returns false when score is null")
    void recordPartialReturnsFalseWhenScoreIsNull() {
        boolean recorded = completionService.recordPartialResultForClosedAttempt(ATTEMPT_ID, null);

        assertThat(recorded).isFalse();
        verify(attemptRepo, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("recordPartialResult throws when attempt is not found")
    void recordPartialThrowsWhenAttemptNotFound() {
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> completionService.recordPartialResultForClosedAttempt(
                ATTEMPT_ID, BigDecimal.valueOf(7.5)))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("recordPartialResult returns false when attempt status is not FAILED")
    void recordPartialReturnsFalseWhenStatusNotFailed() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.COMPLETED)
                .closureReason(ClosureReason.EXPIRED.name())
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(
                ATTEMPT_ID, BigDecimal.valueOf(7.5));

        assertThat(recorded).isFalse();
        verify(resultRepo, never()).save(any());
    }

    @Test
    @DisplayName("recordPartialResult returns false when closureReason is not EXPIRED")
    void recordPartialReturnsFalseWhenReasonNotExpired() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.FAILED)
                .closureReason(ClosureReason.ABANDONED.name())
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(
                ATTEMPT_ID, BigDecimal.valueOf(7.5));

        assertThat(recorded).isFalse();
    }

    @Test
    @DisplayName("recordPartialResult returns false when result already exists")
    void recordPartialReturnsFalseWhenResultAlreadyExists() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.FAILED)
                .closureReason(ClosureReason.EXPIRED.name())
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(resultRepo.findFirstByAttemptId(ATTEMPT_ID))
                .thenReturn(Optional.of(AttemptResultEntity.builder().build()));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(
                ATTEMPT_ID, BigDecimal.valueOf(7.5));

        assertThat(recorded).isFalse();
    }

    @Test
    @DisplayName("closeCorrectionAsExpired returns false when attempt is already closed")
    void closeCorrectionAsExpiredReturnsFalseWhenAlreadyClosed() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean closed = exceptionalClosure.closeCorrectionAsExpired(ATTEMPT_ID, LocalDateTime.MAX);

        assertThat(closed).isFalse();
    }

    @Test
    @DisplayName("closeAutoEvaluationAsExpired closes a hung automatic correction without spending the attempt")
    void closeAutoEvaluationClosesHungCorrectionWithoutSpendingTheAttempt() {
        when(attemptRepo.isAutomaticTheoreticalCorrection(ATTEMPT_ID)).thenReturn(true);
        LocalDateTime submitted = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(20);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(submitted)
                .challengeId(CHALLENGE_ID)
                .countsTowardBudget(Boolean.TRUE)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean closed = exceptionalClosure.closeAutoEvaluationAsExpired(
                ATTEMPT_ID, LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(15));

        assertThat(closed).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getClosureReason()).isEqualTo(ClosureReason.EXPIRED.name());
        // Sin veredicto no hay intento gastado: el alumno puede volver a rendir.
        assertThat(attempt.getCountsTowardBudget()).isFalse();
        // La misma causa que cualquier vencimiento de corrección: Accounting libera la vida.
        verify(closureOutbox).saveAbortedClosure(
                attempt, ClosureReason.EXPIRED.name(), ClosureCause.CORRECTION_DEADLINE);
        verify(attemptRepo).save(attempt);
    }

    @Test
    void automaticDeadlineRechecksThePinnedGradingModeUnderLock() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID)
                .status(AttemptStatus.SUBMITTED).submittedAt(LocalDateTime.MIN).build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptRepo.isAutomaticTheoreticalCorrection(ATTEMPT_ID)).thenReturn(false);
        assertThat(exceptionalClosure.closeAutoEvaluationAsExpired(ATTEMPT_ID, LocalDateTime.MAX)).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(attemptRepo, never()).save(attempt);
    }

    @Test
    @DisplayName("closeAutoEvaluationAsExpired leaves a submission still inside the timeout alone")
    void closeAutoEvaluationLeavesAFreshSubmissionAlone() {
        LocalDateTime submitted = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(5);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(submitted)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean closed = exceptionalClosure.closeAutoEvaluationAsExpired(
                ATTEMPT_ID, LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(15));

        assertThat(closed).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(attemptRepo, never()).save(attempt);
    }

    @Test
    @DisplayName("closeAutoEvaluationAsExpired never closes an attempt whose correction is still running")
    void closeAutoEvaluationLeavesARunningCorrectionAlone() {
        LocalDateTime submitted = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(40);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(submitted)
                .aiEvaluationPending(Boolean.TRUE)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean closed = exceptionalClosure.closeAutoEvaluationAsExpired(
                ATTEMPT_ID, LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(15));

        assertThat(closed).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
    }

    @Test
    @DisplayName("closeActiveAsExpired returns false when attempt is not overdue under clock")
    void closeActiveAsExpiredReturnsFalseWhenNotOverdue() {
        LocalDateTime futureDeadline = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).plusMinutes(30);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.STARTED)
                .expiresAt(futureDeadline)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        boolean closed = exceptionalClosure.closeActiveAsExpired(ATTEMPT_ID);

        assertThat(closed).isFalse();
    }

    @Test
    @DisplayName("closeCorrectionAsExpired returns false when cutoff is not exceeded")
    void closeCorrectionReturnsFalseWhenNotOverdue() {
        LocalDateTime recentSubmission = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(5);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(recentSubmission)
                .build();
        when(attemptRepo.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        LocalDateTime cutoff = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusHours(1);
        boolean closed = exceptionalClosure.closeCorrectionAsExpired(ATTEMPT_ID, cutoff);

        assertThat(closed).isFalse();
    }
}
