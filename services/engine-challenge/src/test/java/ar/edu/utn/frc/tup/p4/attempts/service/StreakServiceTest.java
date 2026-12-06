package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStreaksResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptStreakSnapshotEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptStreakSnapshotRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests for {@link StreakService} covering advisory locking, settings fallbacks,
 * history querying, snapshot upsert, unique daily claims, challenge claims, zero bonuses,
 * and closure retries.
 */
class StreakServiceTest {

    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_1 = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID CHALLENGE_2 = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID CHALLENGE_3 = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID ORG_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Cordoba");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-22T15:00:00Z"), ZoneOffset.UTC);

    private CourseStreakSettingsProvider settingsProvider;
    private AttemptRepository attempts;
    private AttemptResultRepository results;
    private AttemptStreakSnapshotRepository snapshots;
    private StudentStreakClaimRepository claims;
    private StreakScopeLock scopeLock;
    private StreakService service;

    @BeforeEach
    void setUp() {
        settingsProvider = mock(CourseStreakSettingsProvider.class);
        attempts = mock(AttemptRepository.class);
        results = mock(AttemptResultRepository.class);
        snapshots = mock(AttemptStreakSnapshotRepository.class);
        claims = mock(StudentStreakClaimRepository.class);
        scopeLock = mock(StreakScopeLock.class);

        when(claims.insertIfAbsent(any())).thenReturn(1);

        service = new StreakService(
                settingsProvider, attempts, results, snapshots, claims, null,
                scopeLock, CLOCK);
    }

    @Test
    void countersReadUsesOneSnapshotBatchAndDoesNotReadClaims() {
        UUID id = UUID.randomUUID();
        when(snapshots.findAllById(List.of(id))).thenReturn(List.of(AttemptStreakSnapshotEntity.builder()
                .attemptId(id).dailyStreakDays(7).dailyBoostPercent(10).build()));
        assertThat(service.storedCountersOf(List.of(id)).get(id).dailyStreakDays()).isEqualTo(7);
        verify(claims, never()).findByAttemptId(any());
        verify(snapshots, never()).findById(any());
    }

    @Test
    void readsRemoteSettingsBeforeAcquiringTheScopeLock() {
        AttemptEntity attempt = createAttempt(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);
        var order = inOrder(settingsProvider, scopeLock);
        order.verify(settingsProvider).settingsFor(COHORT_ID, ORG_ID);
        order.verify(scopeLock).lock(COHORT_ID, STUDENT_ID);
    }

    @Test
    void unavailableSettingsAbortTheRewardCalculationBeforeAnyClaim() {
        AttemptEntity attempt = createAttempt(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenThrow(new CourseServiceUnavailableException());
        assertThatThrownBy(() -> service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED))
                .isInstanceOf(CourseServiceUnavailableException.class);
        verify(scopeLock, never()).lock(any(), any());
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void returnsNoneWhenAttemptIsInvalidOrRecovery() {
        assertThat(service.evaluateAndClaim(null, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());

        AttemptEntity nullId = AttemptEntity.builder().build();
        assertThat(service.evaluateAndClaim(nullId, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());

        AttemptEntity recovery = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(CHALLENGE_1)
                .courseId(COHORT_ID)
                .studentId(STUDENT_ID)
                .category(ChallengeCategory.RECOVERY)
                .build();
        assertThat(service.evaluateAndClaim(recovery, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());
    }

    @Test
    void suppressedRepeatCannotClaimOrRecomputeStreakRewards() {
        AttemptEntity repeat = createAttempt(UUID.randomUUID(), CHALLENGE_1,
                LocalDateTime.of(2026, 10, 22, 12, 0));
        repeat.setRewardsSuppressed(true);

        assertThat(service.evaluateAndClaim(repeat, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());
        assertThat(service.recomputeAndReplace(repeat, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());
        assertThat(service.simulate(repeat, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());
        assertThat(claims.findByAttemptId(repeat.getId())).isEmpty();
    }

    @Test
    void returnsNoneWhenSettingsDisabled() {
        AttemptEntity attempt = createAttempt(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(StreakSettings.disabled());

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards).isEqualTo(StreakRewards.none());
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void replaysExistingSnapshotAndClaimsOnRetry() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));

        AttemptStreakSnapshotEntity existingSnapshot = AttemptStreakSnapshotEntity.builder()
                .attemptId(attemptId)
                .dailyPassedCount(3)
                .dailyStreakDays(4)
                .challengeStreakCount(5)
                .dailyBoostPercent(10)
                .challengeBoostPercent(5)
                .build();
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(existingSnapshot));

        StudentStreakClaimEntity existingClaim = StudentStreakClaimEntity.builder()
                .id(UUID.randomUUID())
                .courseCohortId(COHORT_ID)
                .userId(STUDENT_ID)
                .attemptId(attemptId)
                .type(StreakRewards.TYPE_DAILY_GOAL)
                .claimDate(LocalDate.of(2026, 10, 22))
                .streakLength(3)
                .bonusXp(50)
                .bonusCoins(100)
                .build();
        when(claims.findByAttemptId(attemptId)).thenReturn(List.of(existingClaim));

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyPassedCount()).isEqualTo(3);
        assertThat(rewards.counters().dailyStreakDays()).isEqualTo(4);
        assertThat(rewards.counters().challengeStreakCount()).isEqualTo(5);
        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(10);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(5);
        assertThat(rewards.claims()).hasSize(1);
        assertThat(rewards.claims().getFirst().type()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
        assertThat(rewards.claims().getFirst().bonusXp()).isEqualTo(50);
        assertThat(rewards.claims().getFirst().bonusCoins()).isEqualTo(100);

        verify(settingsProvider, never()).settingsFor(any(), any());
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void claimsDailyGoalOncePerDayWhenTargetReached() {
        StreakSettings settings = new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(true, 2, 50, 100),
                new StreakSettings.DailyStreak(false, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(false, 3, 5, 10, 5, 1, 20));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        UUID attemptId = UUID.randomUUID();
        LocalDateTime submittedAt = LocalDateTime.of(2026, 10, 22, 12, 0);
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_2, submittedAt);

        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any()))
                .thenReturn(false);

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyPassedCount()).isEqualTo(2);
        assertThat(rewards.claims()).hasSize(1);
        StreakRewards.Claim claim = rewards.claims().getFirst();
        assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
        assertThat(claim.streakLength()).isEqualTo(2);
        assertThat(claim.bonusXp()).isEqualTo(50);
        assertThat(claim.bonusCoins()).isEqualTo(100);

        ArgumentCaptor<StudentStreakClaimEntity> claimCaptor = ArgumentCaptor.forClass(StudentStreakClaimEntity.class);
        verify(claims).insertIfAbsent(claimCaptor.capture());
        assertThat(claimCaptor.getValue().getType()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
        assertThat(claimCaptor.getValue().getClaimDate()).isEqualTo(LocalDate.of(2026, 10, 22));

        // When already claimed today, another attempt does not claim it again
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any()))
                .thenReturn(true);
        UUID attempt3Id = UUID.randomUUID();
        AttemptEntity attempt3 = createAttempt(attempt3Id, CHALLENGE_3, LocalDateTime.of(2026, 10, 22, 14, 0));

        StreakRewards rewards3 = service.evaluateAndClaim(attempt3, AcademicResultStatus.PASSED);
        assertThat(rewards3.claims()).isEmpty();
    }

    @Test
    void claimsDailyStreakOncePerDayAndAppliesBoost() {
        StreakSettings settings = new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(false, 3, 50, 100),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 3, 5, 20),
                new StreakSettings.ChallengeStreak(false, 3, 5, 10, 5, 1, 20));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        UUID attemptId = UUID.randomUUID();
        LocalDateTime submittedAt = LocalDateTime.of(2026, 10, 22, 12, 0);
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, submittedAt);

        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_2, LocalDateTime.of(2026, 10, 20, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL),
                new HistoryItem(UUID.randomUUID(), CHALLENGE_3, LocalDateTime.of(2026, 10, 21, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_STREAK), any()))
                .thenReturn(false);

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyStreakDays()).isEqualTo(3);
        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(5);
        assertThat(rewards.claims()).hasSize(1);
        StreakRewards.Claim claim = rewards.claims().getFirst();
        assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_DAILY_STREAK);
        assertThat(claim.streakLength()).isEqualTo(3);
        assertThat(claim.bonusXp()).isEqualTo(20);
        assertThat(claim.bonusCoins()).isEqualTo(40);
    }

    @Test
    void claimsChallengeStreakOnEveryPassingAttemptAboveMinimum() {
        StreakSettings settings = new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(false, 3, 50, 100),
                new StreakSettings.DailyStreak(false, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(true, 3, 5, 10, 3, 2, 20));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_3, LocalDateTime.of(2026, 10, 22, 12, 0));

        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL),
                new HistoryItem(UUID.randomUUID(), CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 11, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().challengeStreakCount()).isEqualTo(3);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(2);
        assertThat(rewards.claims()).hasSize(1);
        StreakRewards.Claim claim = rewards.claims().getFirst();
        assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_CHALLENGE_STREAK);
        assertThat(claim.streakLength()).isEqualTo(3);
        assertThat(claim.bonusXp()).isEqualTo(5);
        assertThat(claim.bonusCoins()).isEqualTo(10);
    }

    @Test
    void zeroBonusesUpsertSnapshotWithBoostsWithoutClaims() {
        StreakSettings settings = new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(true, 1, 0, 0),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 1, 0, 0, 1, 5, 20),
                new StreakSettings.ChallengeStreak(true, 1, 0, 0, 1, 2, 20));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of());

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(5);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(2);
        assertThat(rewards.claims()).isEmpty();

        verify(snapshots).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void failedAttemptUpsertsSnapshotWithZeroBoostsAndNoClaims() {
        StreakSettings settings = new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(true, 1, 50, 100),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 1, 20, 40, 1, 5, 20),
                new StreakSettings.ChallengeStreak(true, 1, 5, 10, 1, 2, 20));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of());

        StreakRewards rewards = service.evaluateAndClaim(attempt, AcademicResultStatus.FAILED);

        assertThat(rewards.counters().dailyBoostPercent()).isZero();
        assertThat(rewards.counters().challengeBoostPercent()).isZero();
        assertThat(rewards.claims()).isEmpty();

        verify(snapshots).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void invokesScopeLockBeforeEvaluating() {
        StreakSettings settings = StreakSettings.disabled();
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);

        AttemptEntity attempt = createAttempt(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        service.evaluateAndClaim(attempt, AcademicResultStatus.PASSED);

        verify(scopeLock).lock(COHORT_ID, STUDENT_ID);
    }

    @Test
    void simulateKeepsStoredRewardsWhenPassedStaysPassed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 10, 5)));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.PASSED).build()));
        when(claims.findByAttemptId(attemptId)).thenReturn(List.of(
                claim(attemptId, StreakRewards.TYPE_DAILY_GOAL, 3, 50, 100)));

        StreakRewards rewards = service.simulate(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(10);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(5);
        assertThat(rewards.claims()).hasSize(1);
        verify(settingsProvider, never()).settingsFor(any(), any());
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).deleteByAttemptId(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void recomputeAndReplaceKeepsStoredBoostPercentWhenPassedStaysPassed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 10, 5)));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.PASSED).build()));
        when(claims.findByAttemptId(attemptId)).thenReturn(List.of());

        StreakRewards rewards = service.recomputeAndReplace(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(10);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(5);
        verify(settingsProvider, never()).settingsFor(any(), any());
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).deleteByAttemptId(any());
    }

    @Test
    void recomputeAndReplaceDropsClaimsAndBoostsWhenPassedBecomesFailed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 10, 5)));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.PASSED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of());

        StreakRewards rewards = service.recomputeAndReplace(attempt, AcademicResultStatus.FAILED);

        assertThat(rewards.counters().dailyBoostPercent()).isZero();
        assertThat(rewards.counters().challengeBoostPercent()).isZero();
        assertThat(rewards.claims()).isEmpty();
        verify(claims).deleteByAttemptId(attemptId);
        ArgumentCaptor<AttemptStreakSnapshotEntity> captor =
                ArgumentCaptor.forClass(AttemptStreakSnapshotEntity.class);
        verify(snapshots).upsert(captor.capture());
        assertThat(captor.getValue().getDailyBoostPercent()).isZero();
        assertThat(captor.getValue().getChallengeBoostPercent()).isZero();
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void recomputeAndReplaceAwardsDailyClaimWhenFailedBecomesPassed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.FAILED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any())).thenReturn(false);

        StreakRewards rewards = service.recomputeAndReplace(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyPassedCount()).isEqualTo(2);
        assertThat(rewards.claims()).hasSize(1);
        assertThat(rewards.claims().getFirst().type()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
        verify(claims).deleteByAttemptId(attemptId);
        verify(claims).insertIfAbsent(any());
    }

    @Test
    void recomputeAndReplaceSkipsDailyClaimTakenByAnotherAttempt() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.FAILED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any())).thenReturn(true);

        StreakRewards rewards = service.recomputeAndReplace(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).isEmpty();
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void simulateSkipsDailyClaimTakenByAnotherAttemptWithoutWriting() {
        UUID attemptId = UUID.randomUUID();
        UUID otherAttemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.FAILED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any()))
                .thenReturn(Optional.of(claim(otherAttemptId, StreakRewards.TYPE_DAILY_GOAL, 2, 50, 100)));

        StreakRewards rewards = service.simulate(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyPassedCount()).isEqualTo(2);
        assertThat(rewards.claims()).isEmpty();
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).deleteByAttemptId(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void simulateTreatsOwnDailyClaimAsReplaceable() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.FAILED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0),
                        AcademicResultStatus.PASSED, ChallengeCategory.NORMAL)));
        when(claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                eq(COHORT_ID), eq(STUDENT_ID), eq(StreakRewards.TYPE_DAILY_GOAL), any()))
                .thenReturn(Optional.of(claim(attemptId, StreakRewards.TYPE_DAILY_GOAL, 2, 50, 100)));

        StreakRewards rewards = service.simulate(attempt, AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).hasSize(1);
        assertThat(rewards.claims().getFirst().type()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
        verify(snapshots, never()).upsert(any());
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void storedRewardsOfHandlesNullMissingAndPresentSnapshots() {
        assertThat(service.storedRewardsOf(null)).isEmpty();

        UUID missingId = UUID.randomUUID();
        when(snapshots.findById(missingId)).thenReturn(Optional.empty());
        assertThat(service.storedRewardsOf(missingId)).isEmpty();

        UUID attemptId = UUID.randomUUID();
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 12, 8)));
        when(claims.findByAttemptId(attemptId)).thenReturn(List.of(
                claim(attemptId, StreakRewards.TYPE_DAILY_GOAL, 2, 50, 100)));

        Optional<StreakRewards> stored = service.storedRewardsOf(attemptId);
        assertThat(stored).isPresent();
        assertThat(stored.orElseThrow().counters().dailyBoostPercent()).isEqualTo(12);
        assertThat(stored.orElseThrow().claims()).hasSize(1);
    }

    @Test
    void simulateReturnsNoneWhenSettingsDisabled() {
        AttemptEntity attempt = createAttempt(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(StreakSettings.disabled());

        assertThat(service.simulate(attempt, AcademicResultStatus.PASSED)).isEqualTo(StreakRewards.none());
    }

    @Test
    void recomputeAndReplaceZerosSnapshotWhenSettingsDisabledAndSnapshotExisted() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 10, 5)));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.PASSED).build()));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(StreakSettings.disabled());

        StreakRewards rewards = service.recomputeAndReplace(attempt, AcademicResultStatus.FAILED);

        assertThat(rewards).isEqualTo(StreakRewards.none());
        verify(claims).deleteByAttemptId(attemptId);
        ArgumentCaptor<AttemptStreakSnapshotEntity> captor =
                ArgumentCaptor.forClass(AttemptStreakSnapshotEntity.class);
        verify(snapshots).upsert(captor.capture());
        assertThat(captor.getValue().getDailyPassedCount()).isZero();
        assertThat(captor.getValue().getDailyStreakDays()).isZero();
        assertThat(captor.getValue().getChallengeStreakCount()).isZero();
        assertThat(captor.getValue().getDailyBoostPercent()).isZero();
        assertThat(captor.getValue().getChallengeBoostPercent()).isZero();
    }

    @Test
    void streaksOfMapsSnapshotClaimsModifiersAndDefaultTargetFallbacks() {
        assertThat(service.streaksOf(null)).isEmpty();
        assertThat(service.streaksOf(AttemptEntity.builder().build())).isEmpty();

        UUID missingId = UUID.randomUUID();
        when(snapshots.findById(missingId)).thenReturn(Optional.empty());
        assertThat(service.streaksOf(AttemptEntity.builder().id(missingId).build())).isEmpty();

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = createAttempt(attemptId, CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 12, 0));
        when(snapshots.findById(attemptId)).thenReturn(Optional.of(snapshot(attemptId, 10, 5)));
        when(claims.findByAttemptId(attemptId)).thenReturn(List.of(
                claim(attemptId, StreakRewards.TYPE_DAILY_GOAL, 2, 50, 100),
                claim(attemptId, StreakRewards.TYPE_DAILY_STREAK, 4, 20, 40),
                claim(attemptId, StreakRewards.TYPE_CHALLENGE_STREAK, 5, 5, 10)));
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());

        AttemptExperienceModifierRepository modifiersRepo = mock(AttemptExperienceModifierRepository.class);
        when(modifiersRepo.findByAttemptIdOrderByPosition(attemptId)).thenReturn(List.of(
                AttemptExperienceModifierEntity.builder()
                        .type(ExperienceBreakdown.DAILY_STREAK_BOOST).bonusXp(15).build(),
                AttemptExperienceModifierEntity.builder()
                        .type(ExperienceBreakdown.CHALLENGE_STREAK_BOOST).bonusXp(8).build()));

        StreakService withModifiers = new StreakService(
                settingsProvider, attempts, results, snapshots, claims, modifiersRepo, scopeLock, CLOCK);
        Optional<AttemptStreaksResponse> response = withModifiers.streaksOf(attempt);

        assertThat(response).isPresent();
        AttemptStreaksResponse body = response.orElseThrow();
        assertThat(body.dailyGoal().passedToday()).isEqualTo(3);
        assertThat(body.dailyGoal().target()).isEqualTo(2);
        assertThat(body.dailyGoal().bonusXp()).isEqualTo(50);
        assertThat(body.dailyGoal().bonusCoins()).isEqualTo(100);
        assertThat(body.daily().days()).isEqualTo(4);
        assertThat(body.daily().boostPercent()).isEqualTo(10);
        assertThat(body.daily().boostXp()).isEqualTo(15);
        assertThat(body.daily().bonusXp()).isEqualTo(20);
        assertThat(body.daily().bonusCoins()).isEqualTo(40);
        assertThat(body.challenges().count()).isEqualTo(5);
        assertThat(body.challenges().boostPercent()).isEqualTo(5);
        assertThat(body.challenges().boostXp()).isEqualTo(8);
        assertThat(body.challenges().bonusXp()).isEqualTo(5);
        assertThat(body.challenges().bonusCoins()).isEqualTo(10);

        AttemptEntity noCourse = AttemptEntity.builder().id(attemptId).build();
        when(claims.findByAttemptId(attemptId)).thenReturn(null);
        Optional<AttemptStreaksResponse> fallback = service.streaksOf(noCourse);
        assertThat(fallback).isPresent();
        assertThat(fallback.orElseThrow().dailyGoal().target()).isEqualTo(3);
        assertThat(fallback.orElseThrow().daily().boostXp()).isZero();
        assertThat(fallback.orElseThrow().dailyGoal().bonusXp()).isZero();
    }

    @Test
    void evaluateAndClaimFallsBackToCompletedAtAndClockWhenSubmittedAtIsNull() {
        UUID firstId = UUID.randomUUID();
        AttemptEntity completedOnly = AttemptEntity.builder()
                .id(firstId)
                .challengeId(CHALLENGE_1)
                .courseId(COHORT_ID)
                .studentId(STUDENT_ID)
                .organizationId(ORG_ID)
                .category(ChallengeCategory.NORMAL)
                .completedAt(LocalDateTime.of(2026, 10, 22, 14, 0))
                .build();
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(enabledSettings());
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of());

        StreakRewards completedRewards = service.evaluateAndClaim(completedOnly, AcademicResultStatus.PASSED);
        assertThat(completedRewards.counters().dailyPassedCount()).isEqualTo(1);

        UUID secondId = UUID.randomUUID();
        AttemptEntity neitherTimestamp = AttemptEntity.builder()
                .id(secondId)
                .challengeId(CHALLENGE_2)
                .courseId(COHORT_ID)
                .studentId(STUDENT_ID)
                .organizationId(ORG_ID)
                .category(ChallengeCategory.NORMAL)
                .build();

        StreakRewards clockRewards = service.evaluateAndClaim(neitherTimestamp, AcademicResultStatus.PASSED);
        assertThat(clockRewards.counters().dailyPassedCount()).isEqualTo(1);
    }

    private static StreakSettings enabledSettings() {
        return new StreakSettings(
                ZONE,
                new StreakSettings.DailyGoal(true, 2, 50, 100),
                new StreakSettings.DailyStreak(false, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(false, 3, 5, 10, 5, 1, 20));
    }

    private static AttemptStreakSnapshotEntity snapshot(UUID attemptId, int dailyBoost, int challengeBoost) {
        return AttemptStreakSnapshotEntity.builder()
                .attemptId(attemptId)
                .dailyPassedCount(3)
                .dailyStreakDays(4)
                .challengeStreakCount(5)
                .dailyBoostPercent(dailyBoost)
                .challengeBoostPercent(challengeBoost)
                .build();
    }

    private static StudentStreakClaimEntity claim(UUID attemptId, String type, int length, int xp, int coins) {
        return StudentStreakClaimEntity.builder()
                .id(UUID.randomUUID())
                .courseCohortId(COHORT_ID)
                .userId(STUDENT_ID)
                .attemptId(attemptId)
                .type(type)
                .claimDate(LocalDate.of(2026, 10, 22))
                .streakLength(length)
                .bonusXp(xp)
                .bonusCoins(coins)
                .build();
    }

    private AttemptEntity createAttempt(UUID id, UUID challengeId, LocalDateTime submittedAt) {
        return AttemptEntity.builder()
                .id(id)
                .challengeId(challengeId)
                .courseId(COHORT_ID)
                .studentId(STUDENT_ID)
                .organizationId(ORG_ID)
                .category(ChallengeCategory.NORMAL)
                .submittedAt(submittedAt)
                .build();
    }

    private record HistoryItem(
            UUID attemptId,
            UUID challengeId,
            LocalDateTime submittedAt,
            AcademicResultStatus status,
            ChallengeCategory category) implements AttemptRepository.GradedAttemptHistoryItem {
        @Override public UUID getAttemptId() { return attemptId; }
        @Override public UUID getChallengeId() { return challengeId; }
        @Override public LocalDateTime getSubmittedAt() { return submittedAt; }
        @Override public LocalDateTime getCompletedAt() { return null; }
        @Override public AcademicResultStatus getStatus() { return status; }
        @Override public ChallengeCategory getCategory() { return category; }
    }
}
