package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptTimeoutTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalCorrectionReconciler;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

/**
 * Verifies type-specific correction deadline expiration sweeps, active timeout policies
 * (CLOSE, SUBMIT, MARK_LATE), default fallbacks, and candidate failure isolation.
 */
class AttemptExpirationSweepTest {
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final Instant FIXED_NOW = Instant.parse("2026-10-05T18:00:00Z");
    private static final Clock CLOCK = Clock.fixed(FIXED_NOW, UTC);

    @Test
    void expireOverdueAttemptsAppliesDistinctDeadlinesToPracticalAndTheoreticalChallenges() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime practicalCutoff = now.minus(Duration.ofHours(24));
        LocalDateTime theoreticalCutoff = now.minus(Duration.ofHours(72));

        UUID practicalId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID theoreticalId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        AttemptEntity overduePractical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(practicalId).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity overdueTheoretical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(theoreticalId).status(AttemptStatus.SUBMITTED).build();

        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, practicalCutoff, ChallengeType.PRACTICAL))
                .thenReturn(List.of(overduePractical));
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, theoreticalCutoff, ChallengeType.THEORETICAL))
                .thenReturn(List.of(overdueTheoretical));
        when(closures.closeCorrectionAsExpired(practicalId, practicalCutoff)).thenReturn(true);
        when(closures.closeCorrectionAsExpired(theoreticalId, theoreticalCutoff)).thenReturn(true);

        long expiredCount = sweep.expireOverdueAttempts();

        assertThat(expiredCount).isEqualTo(2);
        verify(closures).closeCorrectionAsExpired(practicalId, practicalCutoff);
        verify(closures).closeCorrectionAsExpired(theoreticalId, theoreticalCutoff);
    }

    @Test
    void expireOverdueAttemptsIsolatesIndividualClosureFailures() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime practicalCutoff = now.minus(Duration.ofHours(24));
        LocalDateTime theoreticalCutoff = now.minus(Duration.ofHours(72));

        UUID failingPracticalId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID successfulPracticalId = UUID.fromString("44444444-4444-4444-4444-444444444444");

        AttemptEntity failingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(failingPracticalId).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity successfulAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(successfulPracticalId).status(AttemptStatus.SUBMITTED).build();

        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, practicalCutoff, ChallengeType.PRACTICAL))
                .thenReturn(List.of(failingAttempt, successfulAttempt));
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, theoreticalCutoff, ChallengeType.THEORETICAL))
                .thenReturn(List.of());

        doThrow(new IllegalStateException("simulated closure error")).when(closures)
                .closeCorrectionAsExpired(eq(failingPracticalId), any());
        when(closures.closeCorrectionAsExpired(eq(successfulPracticalId), any())).thenReturn(true);

        long expiredCount = sweep.expireOverdueAttempts();

        assertThat(expiredCount).isEqualTo(1);
        verify(closures).closeCorrectionAsExpired(eq(failingPracticalId), any());
        verify(closures).closeCorrectionAsExpired(eq(successfulPracticalId), any());
    }

    @Test
    void expireOverdueAttemptsReturnsZeroWhenNoOverdueCandidatesFound() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime practicalCutoff = now.minus(Duration.ofHours(24));
        LocalDateTime theoreticalCutoff = now.minus(Duration.ofHours(72));

        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, practicalCutoff, ChallengeType.PRACTICAL))
                .thenReturn(List.of());
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, theoreticalCutoff, ChallengeType.THEORETICAL))
                .thenReturn(List.of());

        long expiredCount = sweep.expireOverdueAttempts();

        assertThat(expiredCount).isZero();
        verify(closures, never()).closeCorrectionAsExpired(any(), any());
    }

    @Test
    void ignoresCandidatesThatBecameTerminalBeforeClosure() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);
        LocalDateTime now = LocalDateTime.now(CLOCK);
        UUID terminalId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        AttemptEntity candidate = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(terminalId).status(AttemptStatus.SUBMITTED).build();

        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(24), ChallengeType.PRACTICAL))
                .thenReturn(List.of(candidate));
        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(72), ChallengeType.THEORETICAL))
                .thenReturn(List.of());
        when(closures.closeCorrectionAsExpired(eq(terminalId), any())).thenReturn(false);

        assertThat(sweep.expireOverdueAttempts()).isZero();
        verify(closures).closeCorrectionAsExpired(eq(terminalId), any());
    }

    /**
     * A student exception closes its attempt at the expiry frozen on the attempt. The sweep selects
     * by that stored {@code expires_at} and does not reread the version due date, which may still be
     * open for the rest of the cohort.
     */
    @Test
    void activeTimeoutsCloseAStudentExceptionAtItsStoredExpiryWhileTheVersionDueDateIsOpen() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        attempt.setEffectiveClosesAt(now.minusSeconds(10));
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .onTimeLimit(TimeLimitAction.CLOSE)
                .dueDate(now.plusDays(30))
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(attempt));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(closures.closeActiveAsExpired(attemptId)).thenReturn(true);

        long processed = sweep.processActiveTimeouts();

        assertThat(processed).isEqualTo(1);
        verify(closures).closeActiveAsExpired(attemptId);
        verify(timeoutTransitions, never()).autoSubmit(any());
    }

    /**
     * Verifies that when an active overdue attempt is configured with {@link TimeLimitAction#CLOSE},
     * the timeout sweep delegates to {@link AttemptExceptionalClosure#closeActiveAsExpired(UUID)}
     * and skips auto-submit or mark-late transitions.
     */
    @Test
    void processActiveTimeoutsClosesAttemptWhenOnTimeLimitIsClose() {
        // Arrange: prepare mocks and an expired attempt with CLOSE action
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID versionId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .onTimeLimit(TimeLimitAction.CLOSE)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(attempt));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(closures.closeActiveAsExpired(attemptId)).thenReturn(true);

        // Act: execute active timeout processing
        long processed = sweep.processActiveTimeouts();

        // Assert: attempt closed as expired, never submitted or marked late
        assertThat(processed).isEqualTo(1);
        verify(closures).closeActiveAsExpired(attemptId);
        verify(timeoutTransitions, never()).autoSubmit(any());
        verify(timeoutTransitions, never()).markLate(any());
    }

    /**
     * Verifies that when an active overdue attempt is configured with {@link TimeLimitAction#SUBMIT},
     * the timeout sweep delegates to {@link AttemptTimeoutTransitions#autoSubmit(UUID)}.
     */
    @Test
    void processActiveTimeoutsAutoSubmitsAttemptWhenOnTimeLimitIsSubmit() {
        // Arrange: prepare mocks and an expired attempt with SUBMIT action
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID versionId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .isLate(false)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .onTimeLimit(TimeLimitAction.SUBMIT)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(attempt));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(timeoutTransitions.autoSubmit(attemptId)).thenReturn(true);

        // Act: execute active timeout processing
        long processed = sweep.processActiveTimeouts();

        // Assert: attempt auto-submitted, never closed directly or marked late
        assertThat(processed).isEqualTo(1);
        verify(timeoutTransitions).autoSubmit(attemptId);
        verify(closures, never()).closeActiveAsExpired(any());
        verify(timeoutTransitions, never()).markLate(any());
    }

    /**
     * Verifies that when an active overdue attempt is configured with {@link TimeLimitAction#MARK_LATE},
     * the timeout sweep delegates to {@link AttemptTimeoutTransitions#markLate(UUID)}.
     */
    @Test
    void processActiveTimeoutsMarksAttemptLateWhenOnTimeLimitIsMarkLate() {
        // Arrange: prepare mocks and an expired attempt with MARK_LATE action
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID versionId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .isLate(false)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .onTimeLimit(TimeLimitAction.MARK_LATE)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(attempt));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(timeoutTransitions.markLate(attemptId)).thenReturn(true);

        // Act: execute active timeout processing
        long processed = sweep.processActiveTimeouts();

        // Assert: attempt marked late, never closed or auto-submitted
        assertThat(processed).isEqualTo(1);
        verify(timeoutTransitions).markLate(attemptId);
        verify(closures, never()).closeActiveAsExpired(any());
        verify(timeoutTransitions, never()).autoSubmit(any());
    }

    /**
     * Verifies that when the challenge version is missing or has a null onTimeLimit policy,
     * the sweep falls back to the safe default action {@link TimeLimitAction#MARK_LATE}.
     */
    @Test
    void processActiveTimeoutsDefaultsToMarkLateWhenVersionNotFoundOrOnTimeLimitNull() {
        // Arrange: candidate 1 with null onTimeLimit, candidate 2 with unresolvable version
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId1 = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID versionId1 = UUID.fromString("77777777-7777-7777-7777-777777777777");
        UUID attemptId2 = UUID.fromString("88888888-8888-8888-8888-888888888888");
        UUID versionId2 = UUID.fromString("99999999-9999-9999-9999-999999999999");
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity attempt1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId1)
                .challengeVersionId(versionId1)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        AttemptEntity attempt2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId2)
                .challengeVersionId(versionId2)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();

        ChallengeVersionEntity versionWithoutAction = ChallengeVersionEntity.builder()
                .id(versionId1)
                .onTimeLimit(null)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now))
                .thenReturn(List.of(attempt1, attempt2));
        when(versions.findById(versionId1)).thenReturn(Optional.of(versionWithoutAction));
        when(versions.findById(versionId2)).thenReturn(Optional.empty());
        when(timeoutTransitions.markLate(any())).thenReturn(true);

        // Act: execute active timeout processing
        long processed = sweep.processActiveTimeouts();

        // Assert: both candidates fallback to markLate and are counted as processed
        assertThat(processed).isEqualTo(2);
        verify(timeoutTransitions).markLate(attemptId1);
        verify(timeoutTransitions).markLate(attemptId2);
    }

    /**
     * Verifies that a theoretical attempt whose version carries no explicit action resolves to
     * SUBMIT (the theoretical default of V44), while the same null version resolves to
     * MARK_LATE for practical challenges. The published ATTEMPT_EXPIRED must always tell the
     * content service what will actually happen.
     */
    @Test
    void processActiveTimeoutsUsesTheTypeSpecificDefaultWhenVersionHasNoAction() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);
        sweep.setChallenges(challenges);

        UUID theoreticalId = UUID.randomUUID();
        UUID practicalId = UUID.randomUUID();
        UUID theoreticalVersionId = UUID.randomUUID();
        UUID practicalVersionId = UUID.randomUUID();
        UUID theoreticalChallengeId = UUID.randomUUID();
        UUID practicalChallengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity theoretical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(theoreticalId)
                .challengeId(theoreticalChallengeId)
                .challengeVersionId(theoreticalVersionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        AttemptEntity practical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(practicalId)
                .challengeId(practicalChallengeId)
                .challengeVersionId(practicalVersionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        ChallengeVersionEntity noAction = ChallengeVersionEntity.builder()
                .id(theoreticalVersionId)
                .build();
        ChallengeVersionEntity practicalNoAction = ChallengeVersionEntity.builder()
                .id(practicalVersionId)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now))
                .thenReturn(List.of(theoretical, practical));
        when(versions.findById(theoreticalVersionId)).thenReturn(Optional.of(noAction));
        when(versions.findById(practicalVersionId)).thenReturn(Optional.of(practicalNoAction));
        when(challenges.findById(theoreticalChallengeId))
                .thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                        .id(theoreticalChallengeId).type(ChallengeType.THEORETICAL).build()));
        when(challenges.findById(practicalChallengeId))
                .thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                        .id(practicalChallengeId).type(ChallengeType.PRACTICAL).build()));
        when(timeoutTransitions.autoSubmit(theoreticalId)).thenReturn(true);
        when(timeoutTransitions.markLate(practicalId)).thenReturn(true);

        long processed = sweep.processActiveTimeouts();

        assertThat(processed).isEqualTo(2);
        verify(timeoutTransitions).autoSubmit(theoreticalId);
        verify(timeoutTransitions).markLate(practicalId);
    }

    /**
     * Verifies failure isolation during timeout processing: an unexpected error while processing
     * one candidate does not interrupt or prevent remaining candidates from being processed.
     */
    @Test
    void processActiveTimeoutsContinuesWhenCandidateFails() {
        // Arrange: failing candidate followed by successful candidate
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID failingId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID successfulId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        UUID versionId = UUID.fromString("77777777-7777-7777-7777-777777777777");
        LocalDateTime now = LocalDateTime.now(CLOCK);

        AttemptEntity failingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(failingId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();
        AttemptEntity successfulAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(successfulId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusSeconds(10))
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .onTimeLimit(TimeLimitAction.SUBMIT)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now))
                .thenReturn(List.of(failingAttempt, successfulAttempt));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        doThrow(new IllegalStateException("simulated failure")).when(timeoutTransitions).autoSubmit(failingId);
        when(timeoutTransitions.autoSubmit(successfulId)).thenReturn(true);

        // Act: execute active timeout processing
        long processed = sweep.processActiveTimeouts();

        // Assert: isolation ensures successful attempt is processed despite failing attempt exception
        assertThat(processed).isEqualTo(1);
        verify(timeoutTransitions).autoSubmit(failingId);
        verify(timeoutTransitions).autoSubmit(successfulId);
    }

    @Test
    void expireOverdueAttemptsRecoversTheoreticalCorrectionBeforeExpiring() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        TheoreticalAttemptFactReader factReader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(factReader, transitions);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, null, null, reconciler, CLOCK, new AttemptExpirationProperties(24, 72));

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime practicalCutoff = now.minus(Duration.ofHours(24));
        LocalDateTime theoreticalCutoff = now.minus(Duration.ofHours(72));

        UUID theoreticalId = UUID.fromString("88888888-8888-8888-8888-888888888888");
        AttemptEntity overdueTheoretical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(theoreticalId)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, practicalCutoff, ChallengeType.PRACTICAL))
                .thenReturn(List.of());
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, theoreticalCutoff, ChallengeType.THEORETICAL))
                .thenReturn(List.of(overdueTheoretical));

        CorrectionFact correction = new CorrectionFact("COMPLETED", java.math.BigDecimal.valueOf(85));
        when(factReader.findCorrection(theoreticalId)).thenReturn(Optional.of(correction));

        long expiredCount = sweep.expireOverdueAttempts();

        assertThat(expiredCount).isEqualTo(0);
        verify(transitions).correctAttempt(any(), eq(theoreticalId), eq(correction), eq(ChallengeType.THEORETICAL));
        verify(closures, never()).closeCorrectionAsExpired(eq(theoreticalId), any());
    }

    @Test
    void expireOverdueAttemptsFallsBackToExpiringWhenTheoreticalCorrectionNotFoundOrFails() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        TheoreticalAttemptFactReader factReader = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        TheoreticalCorrectionReconciler reconciler = new TheoreticalCorrectionReconciler(factReader, transitions);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, null, null, reconciler, CLOCK, new AttemptExpirationProperties(24, 72));

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime practicalCutoff = now.minus(Duration.ofHours(24));
        LocalDateTime theoreticalCutoff = now.minus(Duration.ofHours(72));

        UUID theoreticalId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        AttemptEntity overdueTheoretical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(theoreticalId)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, practicalCutoff, ChallengeType.PRACTICAL))
                .thenReturn(List.of());
        when(attempts.findOverdueByChallengeType(AttemptStatus.SUBMITTED, theoreticalCutoff, ChallengeType.THEORETICAL))
                .thenReturn(List.of(overdueTheoretical));

        when(factReader.findCorrection(theoreticalId)).thenThrow(new RuntimeException("Remote T04 timeout"));
        when(closures.closeCorrectionAsExpired(eq(theoreticalId), any())).thenReturn(true);

        long expiredCount = sweep.expireOverdueAttempts();

        assertThat(expiredCount).isEqualTo(1);
        verify(closures).closeCorrectionAsExpired(eq(theoreticalId), any());
    }

    @Test
    void expireOverdueAttemptsFinalizesAiPendingAttemptThroughRewardFinalizer() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptRewardFinalizer finalizer = mock(AttemptRewardFinalizer.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);
        sweep.setAiFinalizer(finalizer);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        UUID pendingId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(pendingId)
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(true)
                .build();

        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(24), ChallengeType.PRACTICAL))
                .thenReturn(List.of(pending));
        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(72), ChallengeType.THEORETICAL))
                .thenReturn(List.of());
        when(finalizer.finalizeOverdueAttempt(pendingId, now.minusHours(24))).thenReturn(true);

        assertThat(sweep.expireOverdueAttempts()).isEqualTo(1);
        verify(finalizer).finalizeOverdueAttempt(pendingId, now.minusHours(24));
        verify(closures, never()).closeCorrectionAsExpired(eq(pendingId), any());
    }

    @Test
    void expireOverdueAttemptsRechecksClosureWhenFinalizerDeclines() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptRewardFinalizer finalizer = mock(AttemptRewardFinalizer.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);
        sweep.setAiFinalizer(finalizer);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        UUID pendingId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        AttemptEntity pending = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(pendingId)
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(true)
                .build();

        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(24), ChallengeType.PRACTICAL))
                .thenReturn(List.of(pending));
        when(attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, now.minusHours(72), ChallengeType.THEORETICAL))
                .thenReturn(List.of());
        when(finalizer.finalizeOverdueAttempt(pendingId, now.minusHours(24))).thenReturn(false);
        when(closures.closeCorrectionAsExpired(pendingId, now.minusHours(24))).thenReturn(false);

        assertThat(sweep.expireOverdueAttempts()).isZero();
        verify(finalizer).finalizeOverdueAttempt(pendingId, now.minusHours(24));
        verify(closures).closeCorrectionAsExpired(pendingId, now.minusHours(24));
    }

    @Test
    void processAbandonedStartedAttemptsClosesOverdueAttempts() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime abandonedCutoff = now.minusHours(48);
        UUID attemptId1 = UUID.randomUUID();
        UUID attemptId2 = UUID.randomUUID();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId1).status(AttemptStatus.STARTED).isLate(true).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId2).status(AttemptStatus.STARTED).isLate(true).build();

        when(attempts.findAbandonedLateAttempts(AttemptStatus.STARTED, abandonedCutoff))
                .thenReturn(List.of(a1, a2));
        when(closures.closeAsAbandoned(attemptId1, abandonedCutoff)).thenReturn(true);
        when(closures.closeAsAbandoned(attemptId2, abandonedCutoff)).thenReturn(true);

        long closed = sweep.processAbandonedStartedAttempts();

        assertThat(closed).isEqualTo(2);
        verify(closures).closeAsAbandoned(attemptId1, abandonedCutoff);
        verify(closures).closeAsAbandoned(attemptId2, abandonedCutoff);
    }

    @Test
    void processAbandonedStartedAttemptsIsolatesIndividualFailures() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime abandonedCutoff = now.minusHours(48);
        UUID failId = UUID.randomUUID();
        UUID successId = UUID.randomUUID();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(failId).status(AttemptStatus.STARTED).isLate(true).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(successId).status(AttemptStatus.STARTED).isLate(true).build();

        when(attempts.findAbandonedLateAttempts(AttemptStatus.STARTED, abandonedCutoff))
                .thenReturn(List.of(a1, a2));
        doThrow(new RuntimeException("database timeout")).when(closures).closeAsAbandoned(eq(failId), any());
        when(closures.closeAsAbandoned(successId, abandonedCutoff)).thenReturn(true);

        long closed = sweep.processAbandonedStartedAttempts();

        assertThat(closed).isEqualTo(1);
        verify(closures).closeAsAbandoned(failId, abandonedCutoff);
        verify(closures).closeAsAbandoned(successId, abandonedCutoff);
    }

    @Test
    void processOverduePendingManualReturnsZeroWhenDisabledByDefault() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);

        long closed = sweep.processOverduePendingManual();

        assertThat(closed).isZero();
        verify(attempts, never()).findOverduePendingManualAttempts(any(), any());
    }

    @Test
    void processOverduePendingManualClosesOverdueAttemptsWhenEnabled() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationProperties props = new AttemptExpirationProperties(24, 72, 168, 48, true);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, null, null, null, CLOCK, props);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime manualCutoff = now.minusHours(168);
        UUID attemptId = UUID.randomUUID();

        AttemptEntity a = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.PENDING_MANUAL).build();

        when(attempts.findOverduePendingManualAttempts(AttemptStatus.PENDING_MANUAL, manualCutoff))
                .thenReturn(List.of(a));
        when(closures.closePendingManualAsExpired(attemptId, manualCutoff)).thenReturn(true);

        long closed = sweep.processOverduePendingManual();

        assertThat(closed).isEqualTo(1);
        verify(closures).closePendingManualAsExpired(attemptId, manualCutoff);
    }

    @Test
    void processOverduePendingManualIsolatesIndividualFailuresWhenEnabled() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationProperties props = new AttemptExpirationProperties(24, 72, 168, 48, true);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, null, null, null, CLOCK, props);

        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime manualCutoff = now.minusHours(168);
        UUID failId = UUID.randomUUID();
        UUID successId = UUID.randomUUID();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(failId).status(AttemptStatus.PENDING_MANUAL).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(successId).status(AttemptStatus.PENDING_MANUAL).build();

        when(attempts.findOverduePendingManualAttempts(AttemptStatus.PENDING_MANUAL, manualCutoff))
                .thenReturn(List.of(a1, a2));
        doThrow(new RuntimeException("lock error")).when(closures).closePendingManualAsExpired(eq(failId), any());
        when(closures.closePendingManualAsExpired(eq(successId), any())).thenReturn(true);

        long closed = sweep.processOverduePendingManual();

        assertThat(closed).isEqualTo(1);
        verify(closures).closePendingManualAsExpired(failId, manualCutoff);
        verify(closures).closePendingManualAsExpired(successId, manualCutoff);
    }

    @Test
    void expirationPropertiesDefaultConstructorInitializesCorrectly() {
        AttemptExpirationProperties properties = new AttemptExpirationProperties(24L, 72L);
        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(72));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(168));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(48));
        assertThat(properties.isManualExpirationEnabled()).isFalse();
    }

    @Test
    void expirationPropertiesFullConstructorInitializesCorrectly() {
        AttemptExpirationProperties properties = new AttemptExpirationProperties(12L, 36L, 72L, 24L, true);
        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(12));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(36));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(72));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.isManualExpirationEnabled()).isTrue();
    }

    @Test
    void processActiveTimeoutsExpiresAnInvertedDeadlineBeforeApplyingSubmit() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity inverted = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusMinutes(1))
                .expiresAt(now.minusMinutes(2))
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(inverted));
        when(versions.findById(versionId)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(versionId).onTimeLimit(TimeLimitAction.SUBMIT).build()));
        when(closures.closeActiveAsExpired(attemptId)).thenReturn(true);

        assertThat(sweep.processActiveTimeouts()).isEqualTo(1);
        verify(closures).closeActiveAsExpired(attemptId);
        verify(timeoutTransitions, never()).autoSubmit(any());
        verify(timeoutTransitions, never()).markLate(any());
    }

    @Test
    void processActiveTimeoutsKeepsMarkingAnInvertedDeadlineLate() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptTimeoutTransitions timeoutTransitions = mock(AttemptTimeoutTransitions.class);
        ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, timeoutTransitions, versions, CLOCK, 24, 72);

        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity inverted = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeVersionId(versionId)
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusMinutes(1))
                .expiresAt(now.minusMinutes(2))
                .isLate(false)
                .build();

        when(attempts.findActiveExpiredAttempts(AttemptStatus.STARTED, now)).thenReturn(List.of(inverted));
        when(versions.findById(versionId)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(versionId).onTimeLimit(TimeLimitAction.MARK_LATE).build()));
        when(timeoutTransitions.markLate(attemptId)).thenReturn(true);

        assertThat(sweep.processActiveTimeouts()).isEqualTo(1);
        verify(timeoutTransitions).markLate(attemptId);
        verify(closures, never()).closeActiveAsExpired(any());
        verify(timeoutTransitions, never()).autoSubmit(any());
    }

    @Test
    void processStaleProvisioningAttemptsCancelsOnlyTheClosuresThatSucceed() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);
        LocalDateTime cutoff = LocalDateTime.now(CLOCK).minusHours(1);
        UUID cancelledId = UUID.randomUUID();
        UUID activatedId = UUID.randomUUID();

        when(attempts.findStaleSyncProvisioningAttempts(
                AttemptStatus.PROVISIONING, cutoff, null, PageRequest.of(0, AttemptExpirationSweep.PROVISIONING_BATCH)))
                .thenReturn(List.of(cancelledId, activatedId));
        when(closures.closeStaleProvisioningAsCancelled(cancelledId, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .thenReturn(true);
        when(closures.closeStaleProvisioningAsCancelled(activatedId, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .thenReturn(false);

        assertThat(sweep.processStaleProvisioningAttempts()).isEqualTo(1);
        verify(closures).closeStaleProvisioningAsCancelled(cancelledId, cutoff, "SYNC_PROVISIONING_TIMEOUT");
        verify(closures).closeStaleProvisioningAsCancelled(activatedId, cutoff, "SYNC_PROVISIONING_TIMEOUT");
    }

    @Test
    void processStaleProvisioningAttemptsIsolatesIndividualFailures() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(attempts, closures, CLOCK, 24, 72);
        LocalDateTime cutoff = LocalDateTime.now(CLOCK).minusHours(1);
        UUID failId = UUID.randomUUID();
        UUID successId = UUID.randomUUID();

        when(attempts.findStaleSyncProvisioningAttempts(
                AttemptStatus.PROVISIONING, cutoff, null, PageRequest.of(0, AttemptExpirationSweep.PROVISIONING_BATCH)))
                .thenReturn(List.of(failId, successId));
        doThrow(new RuntimeException("lock timeout"))
                .when(closures).closeStaleProvisioningAsCancelled(eq(failId), any(), any());
        when(closures.closeStaleProvisioningAsCancelled(successId, cutoff, "SYNC_PROVISIONING_TIMEOUT"))
                .thenReturn(true);

        assertThat(sweep.processStaleProvisioningAttempts()).isEqualTo(1);
        verify(closures).closeStaleProvisioningAsCancelled(eq(failId), any(), any());
        verify(closures).closeStaleProvisioningAsCancelled(successId, cutoff, "SYNC_PROVISIONING_TIMEOUT");
    }

    @Test
    void expireOverdueAttemptsAggregatesAllSubSweepsSuccessfully() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExceptionalClosure closures = mock(AttemptExceptionalClosure.class);
        AttemptExpirationProperties props = new AttemptExpirationProperties(24, 72, 168, 48, true);
        AttemptExpirationSweep sweep = new AttemptExpirationSweep(
                attempts, closures, null, null, null, CLOCK, props);

        UUID practicalId = UUID.randomUUID();
        UUID theoreticalId = UUID.randomUUID();
        UUID abandonedId = UUID.randomUUID();
        UUID staleProvisioningId = UUID.randomUUID();
        UUID manualId = UUID.randomUUID();

        AttemptEntity practical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(practicalId).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity theoretical = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(theoreticalId).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity abandoned = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(abandonedId).status(AttemptStatus.STARTED).isLate(true).build();
        AttemptEntity manual = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(manualId).status(AttemptStatus.PENDING_MANUAL).build();

        when(attempts.findOverdueByChallengeType(eq(AttemptStatus.SUBMITTED), any(), eq(ChallengeType.PRACTICAL)))
                .thenReturn(List.of(practical));
        when(attempts.findOverdueByChallengeType(eq(AttemptStatus.SUBMITTED), any(), eq(ChallengeType.THEORETICAL)))
                .thenReturn(List.of(theoretical));
        when(attempts.findAbandonedLateAttempts(eq(AttemptStatus.STARTED), any()))
                .thenReturn(List.of(abandoned));
        when(attempts.findStaleSyncProvisioningAttempts(eq(AttemptStatus.PROVISIONING), any(), any(), any()))
                .thenReturn(List.of(staleProvisioningId));
        when(attempts.findOverduePendingManualAttempts(eq(AttemptStatus.PENDING_MANUAL), any()))
                .thenReturn(List.of(manual));

        when(closures.closeCorrectionAsExpired(eq(practicalId), any())).thenReturn(true);
        when(closures.closeCorrectionAsExpired(eq(theoreticalId), any())).thenReturn(true);
        when(closures.closeAsAbandoned(eq(abandonedId), any())).thenReturn(true);
        when(closures.closeStaleProvisioningAsCancelled(eq(staleProvisioningId), any(), any())).thenReturn(true);
        when(closures.closePendingManualAsExpired(eq(manualId), any())).thenReturn(true);

        long total = sweep.expireOverdueAttempts();

        assertThat(total).isEqualTo(5);
    }
}
