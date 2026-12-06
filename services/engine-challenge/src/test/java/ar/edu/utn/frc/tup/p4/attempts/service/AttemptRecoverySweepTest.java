package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;

/**
 * Unit tests covering {@link AttemptRecoverySweep} batch validation, page rotation,
 * deterministic recovery receipt hashing, and candidate-level fault isolation.
 */
class AttemptRecoverySweepTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptRecoverySweepTest.class);

    private static final java.time.Clock CLOCK = java.time.Clock.fixed(
            Instant.parse("2026-11-04T12:00:00Z"), ZoneOffset.UTC);
    private static final Duration MAX_AGE = Duration.ofDays(7);
    private static final Duration MAX_DELAY = Duration.ofMinutes(30);
    private static final AttemptRecoverySweep.Backoff BACKOFF = new AttemptRecoverySweep.Backoff(MAX_AGE, MAX_DELAY);

    private AttemptRepository attemptRepository;
    private AttemptFactTransitions factTransitions;
    private AttemptRecoveryStrategy strategy;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptRepository.class);
        factTransitions = mock(AttemptFactTransitions.class);
        strategy = mock(AttemptRecoveryStrategy.class);
        when(strategy.challengeType()).thenReturn(ChallengeType.PRACTICAL);
        when(strategy.receiptPrefix()).thenReturn("practical-recovery:");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -100})
    void rejectsNonPositiveBatchSizeWithDescriptiveMessage(int invalidSize) {
        when(strategy.challengeType()).thenReturn(ChallengeType.PRACTICAL);
        assertThatThrownBy(() -> new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, invalidSize, LOGGER, CLOCK, BACKOFF))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation batch size must be positive");

        when(strategy.challengeType()).thenReturn(ChallengeType.THEORETICAL);
        assertThatThrownBy(() -> new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, invalidSize, LOGGER, CLOCK, BACKOFF))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Theoretical reconciliation batch size must be positive");
    }

    @Test
    void rejectsNonPositiveAgeCapAndDelayCeiling() {
        assertThatThrownBy(() -> new AttemptRecoverySweep(attemptRepository, factTransitions, strategy, 10, LOGGER,
                CLOCK, new AttemptRecoverySweep.Backoff(Duration.ZERO, MAX_DELAY)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation max age must be positive");

        assertThatThrownBy(() -> new AttemptRecoverySweep(attemptRepository, factTransitions, strategy, 10, LOGGER,
                CLOCK, new AttemptRecoverySweep.Backoff(MAX_AGE, Duration.ofMillis(-1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Practical reconciliation max delay must be positive");
    }

    @Test
    void advancesPageWhenNextSliceExistsAndRotatesToZeroOnLastSlice() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 2, LOGGER, CLOCK, BACKOFF);

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).status(AttemptStatus.SUBMITTED).build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(
                        new SliceImpl<>(List.of(a1), PageRequest.of(0, 2, Sort.by("id")), true),
                        new SliceImpl<>(List.of(a2), PageRequest.of(1, 2, Sort.by("id")), false),
                        new SliceImpl<>(List.of(), PageRequest.of(0, 2, Sort.by("id")), false));

        sweep.reconcile();
        sweep.reconcile();
        sweep.reconcile();

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(attemptRepository, times(3)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                pageableCaptor.capture());

        List<Pageable> captured = pageableCaptor.getAllValues();
        assertThat(captured.get(0).getPageNumber()).isEqualTo(0);
        assertThat(captured.get(1).getPageNumber()).isEqualTo(1);
        assertThat(captured.get(2).getPageNumber()).isEqualTo(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unconfirmedSubmissionDoesNotApplyACorrection(boolean autoSubmitted) {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity started = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId)
                .status(autoSubmitted ? AttemptStatus.SUBMITTED : AttemptStatus.STARTED)
                .finalizationPending(autoSubmitted).build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenReturn(new SliceImpl<>(List.of(started)));
        when(strategy.findSubmission(attemptId)).thenReturn(Optional.empty());

        sweep.reconcile();

        verify(strategy).findSubmission(attemptId);
        verify(strategy, never()).findCorrection(any());
        verifyNoInteractions(factTransitions);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void authoritativeSubmissionAndCorrectionApplyDeterministicReceipts(boolean autoSubmitted) {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity started = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId)
                .status(autoSubmitted ? AttemptStatus.SUBMITTED : AttemptStatus.STARTED)
                .finalizationPending(autoSubmitted).build();
        Instant submittedAt = Instant.parse("2026-10-14T02:00:00Z");
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("95.50"));

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenReturn(new SliceImpl<>(List.of(started)));
        when(strategy.findSubmission(attemptId)).thenReturn(Optional.of(submittedAt));
        when(strategy.findCorrection(attemptId)).thenReturn(Optional.of(correction));
        when(strategy.correctionScoreKey(correction)).thenReturn("score:95.50");

        sweep.reconcile();

        UUID expectedFinalizationReceipt = UUID.nameUUIDFromBytes(
                ("practical-recovery:" + attemptId + ":finalized:" + submittedAt).getBytes(StandardCharsets.UTF_8));
        UUID expectedCorrectionReceipt = UUID.nameUUIDFromBytes(
                ("practical-recovery:" + attemptId + ":corrected:COMPLETED:score:95.50")
                        .getBytes(StandardCharsets.UTF_8));

        verify(factTransitions).applyFinalization(
                eq(expectedFinalizationReceipt), eq(attemptId), eq(submittedAt), eq(ChallengeType.PRACTICAL));
        verify(factTransitions).correctAttempt(
                eq(expectedCorrectionReceipt), eq(attemptId), eq(correction), eq(ChallengeType.PRACTICAL));
    }

    @Test
    void submittedAttemptOnlyChecksCorrectionWithoutSubmissionLookup() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity submitted = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.SUBMITTED).build();
        CorrectionFact correction = new CorrectionFact("FAILED", BigDecimal.ZERO);

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenReturn(new SliceImpl<>(List.of(submitted)));
        when(strategy.findCorrection(attemptId)).thenReturn(Optional.of(correction));
        when(strategy.correctionScoreKey(correction)).thenReturn("score:0");

        sweep.reconcile();

        verify(strategy, never()).findSubmission(any());
        UUID expectedCorrectionReceipt = UUID.nameUUIDFromBytes(
                ("practical-recovery:" + attemptId + ":corrected:FAILED:score:0").getBytes(StandardCharsets.UTF_8));
        verify(factTransitions).correctAttempt(
                eq(expectedCorrectionReceipt), eq(attemptId), eq(correction), eq(ChallengeType.PRACTICAL));
    }

    @Test
    void submittedAttemptWithoutCorrectionDoesNotTriggerTransitions() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity submitted = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.SUBMITTED).build();

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenReturn(new SliceImpl<>(List.of(submitted)));
        when(strategy.findCorrection(attemptId)).thenReturn(Optional.empty());

        sweep.reconcile();

        verify(strategy, never()).findSubmission(any());
        verify(strategy).findCorrection(attemptId);
        verifyNoInteractions(factTransitions);
    }

    @Test
    void isolatesCandidateFailuresAndContinuesProcessingSubsequentCandidates() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        UUID failingId = UUID.randomUUID();
        UUID healthyId = UUID.randomUUID();
        AttemptEntity failingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(failingId).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity healthyAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(healthyId).status(AttemptStatus.SUBMITTED).build();
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("80.00"));

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenReturn(new SliceImpl<>(List.of(failingAttempt, healthyAttempt)));
        when(strategy.findCorrection(failingId)).thenThrow(new IllegalStateException("Remote connection failure"));
        when(strategy.findCorrection(healthyId)).thenReturn(Optional.of(correction));
        when(strategy.correctionScoreKey(correction)).thenReturn("score:80.00");

        sweep.reconcile();

        // The healthy candidate must be recovered despite the previous candidate throwing an exception
        UUID expectedHealthyReceipt = UUID.nameUUIDFromBytes(
                ("practical-recovery:" + healthyId + ":corrected:COMPLETED:score:80.00")
                        .getBytes(StandardCharsets.UTF_8));
        verify(factTransitions).correctAttempt(
                eq(expectedHealthyReceipt), eq(healthyId), eq(correction), eq(ChallengeType.PRACTICAL));
    }

    @Test
    void verifiesStarvationFreeRotationWhenCandidatesAreRecovered() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 2, LOGGER, CLOCK, BACKOFF);

        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id1).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id2).status(AttemptStatus.SUBMITTED).build();
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("100.00"));

        when(strategy.findCorrection(id1)).thenReturn(Optional.of(correction));
        when(strategy.correctionScoreKey(correction)).thenReturn("score:100.00");
        when(strategy.findCorrection(id2)).thenReturn(Optional.empty());

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(
                        new SliceImpl<>(List.of(a1), PageRequest.of(0, 2, Sort.by("id")), true),
                        new SliceImpl<>(List.of(a2), PageRequest.of(0, 2, Sort.by("id")), true));

        // First sweep: candidate a1 is recovered, cursor advances round-robin
        sweep.reconcile();

        // Second sweep: candidate a2 is checked on next page (page 1) to prevent starvation
        sweep.reconcile();

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(attemptRepository, times(2)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                pageableCaptor.capture());

        List<Pageable> captured = pageableCaptor.getAllValues();
        assertThat(captured.get(0).getPageNumber()).isEqualTo(0);
        // Starvation-free rotation: advances sequentially to page 1
        assertThat(captured.get(1).getPageNumber()).isEqualTo(1);
    }

    @Test
    void maintainsPageAdvanceWhenCandidatesFailOrHaveNoExternalFacts() {
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 2, LOGGER, CLOCK, BACKOFF);

        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id1).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id2).status(AttemptStatus.SUBMITTED).build();

        when(strategy.findCorrection(id1)).thenThrow(new IllegalStateException("External timeout"));
        when(strategy.findCorrection(id2)).thenReturn(Optional.empty());

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(Pageable.class)))
                .thenReturn(
                        new SliceImpl<>(List.of(a1), PageRequest.of(0, 2, Sort.by("id")), true),
                        new SliceImpl<>(List.of(a2), PageRequest.of(1, 2, Sort.by("id")), false));

        sweep.reconcile();
        sweep.reconcile();

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(attemptRepository, times(2)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                pageableCaptor.capture());

        List<Pageable> captured = pageableCaptor.getAllValues();
        assertThat(captured.get(0).getPageNumber()).isEqualTo(0);
        // Since no candidate was successfully recovered, page advanced normally to 1
        assertThat(captured.get(1).getPageNumber()).isEqualTo(1);
    }

    private AttemptEntity submittedSince(UUID id, Duration age) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(LocalDateTime.now(CLOCK).minus(age)).build();
    }

    private void stubCandidates(AttemptEntity... candidates) {
        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(any(), any(), any()))
                .thenAnswer(call -> new SliceImpl<>(List.of(candidates)));
    }

    @Test
    void recentSubmittedAttemptIsQueriedOnEverySweep() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, Duration.ofMinutes(2)));
        when(strategy.findCorrection(id)).thenReturn(Optional.empty());
        MutableClock clock = new MutableClock(CLOCK.instant());
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, clock, BACKOFF);

        sweep.reconcile();
        clock.advance(Duration.ofSeconds(60));
        sweep.reconcile();

        verify(strategy, times(2)).findCorrection(id);
    }

    @Test
    void oldSubmittedAttemptIsQueriedAtTheDelayCeiling() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, Duration.ofHours(4)));
        when(strategy.findCorrection(id)).thenReturn(Optional.empty());
        MutableClock clock = new MutableClock(CLOCK.instant());
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, clock, BACKOFF);

        sweep.reconcile();
        for (int minute = 1; minute <= 20; minute++) {
            clock.advance(Duration.ofMinutes(1));
            sweep.reconcile();
        }

        // 21 sweeps in 20 minutes: a 4 h old attempt waits 30 min (the cap) between reads.
        verify(strategy, times(1)).findCorrection(id);
        clock.advance(Duration.ofMinutes(11));
        sweep.reconcile();
        verify(strategy, times(2)).findCorrection(id);
    }

    @Test
    void intermediateAgedAttemptIsQueriedWithGrowingSpacing() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, Duration.ofMinutes(40)));
        when(strategy.findCorrection(id)).thenReturn(Optional.empty());
        MutableClock clock = new MutableClock(CLOCK.instant());
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, clock, BACKOFF);

        sweep.reconcile();
        // A 40 min old attempt waits a quarter of its age (10 min), and the wait grows with it.
        clock.advance(Duration.ofMinutes(11));
        sweep.reconcile();
        verify(strategy, times(1)).findCorrection(id);

        clock.advance(Duration.ofMinutes(3));
        sweep.reconcile();
        verify(strategy, times(2)).findCorrection(id);
    }

    @Test
    void attemptOlderThanMaxAgeIsNotQueriedAndIsLoggedOnce() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, MAX_AGE.plusHours(1)));
        Logger logger = mock(Logger.class);
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, logger, CLOCK, BACKOFF);

        sweep.reconcile();
        sweep.reconcile();

        verify(strategy, never()).findCorrection(any());
        verify(strategy, never()).findSubmission(any());
        verify(logger, times(1)).warn(any(String.class), any(Object.class), eq(id));
    }

    @Test
    void givenUpAttemptIsLoggedAgainAfterTheAgeWindow() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, MAX_AGE.plusHours(1)));
        Logger logger = mock(Logger.class);
        MutableClock clock = new MutableClock(CLOCK.instant());
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, logger, clock, BACKOFF);

        sweep.reconcile();
        clock.advance(MAX_AGE.plusDays(1));
        sweep.reconcile();

        verify(logger, times(2)).warn(any(String.class), any(Object.class), eq(id));
    }

    @Test
    void agedOutAttemptIsRecoveredWhileWithinMaxAge() {
        UUID id = UUID.randomUUID();
        stubCandidates(submittedSince(id, MAX_AGE.minusHours(1)));
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("70.00"));
        when(strategy.findCorrection(id)).thenReturn(Optional.of(correction));
        when(strategy.correctionScoreKey(correction)).thenReturn("score:70.00");
        AttemptRecoverySweep sweep = new AttemptRecoverySweep(
                attemptRepository, factTransitions, strategy, 10, LOGGER, CLOCK, BACKOFF);

        sweep.reconcile();

        verify(factTransitions).correctAttempt(any(), eq(id), eq(correction), eq(ChallengeType.PRACTICAL));
    }

    /** Test clock that can be advanced explicitly. */
    private static final class MutableClock extends java.time.Clock {
        private Instant now;

        MutableClock(Instant start) {
            now = start;
        }

        void advance(Duration step) {
            now = now.plus(step);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public java.time.Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
