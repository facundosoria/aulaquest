package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptStreakSnapshotRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.math.BigDecimal;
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
 * An LLM attempt grants experience only and Accounting never credits its coins, so its streak
 * bonuses must not carry coins either: the summary of the attempt has to show what Accounting
 * pays. A normal attempt keeps paying the coin bonuses.
 */
class LlmStreakBonusCoinsTest {

    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_1 = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID CHALLENGE_2 = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID CHALLENGE_3 = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID ORG_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Cordoba");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-22T15:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOON = LocalDateTime.of(2026, 10, 22, 12, 0);

    private CourseStreakSettingsProvider settingsProvider;
    private AttemptRepository attempts;
    private AttemptResultRepository results;
    private AttemptStreakSnapshotRepository snapshots;
    private StudentStreakClaimRepository claims;
    private StreakService service;

    @BeforeEach
    void setUp() {
        settingsProvider = mock(CourseStreakSettingsProvider.class);
        attempts = mock(AttemptRepository.class);
        results = mock(AttemptResultRepository.class);
        snapshots = mock(AttemptStreakSnapshotRepository.class);
        claims = mock(StudentStreakClaimRepository.class);
        when(claims.insertIfAbsent(any())).thenReturn(1);
        service = new StreakService(settingsProvider, attempts, results, snapshots, claims, null,
                mock(StreakScopeLock.class), CLOCK);
    }

    @Test
    void llmChallengeStreakKeepsTheBonusXpButPaysNoCoins() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).singleElement().satisfies(claim -> {
            assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_CHALLENGE_STREAK);
            assertThat(claim.bonusXp()).isEqualTo(5);
            assertThat(claim.bonusCoins()).isZero();
        });
        assertThat(rewards.totalBonusCoins()).isZero();
        assertThat(rewards.totalBonusXp()).isEqualTo(5);
    }

    @Test
    void llmChallengeStreakIsStoredWithoutCoinsSoItIsNeverRecordedAsPaid() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();

        service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        StudentStreakClaimEntity stored = storedClaim();
        assertThat(stored.getType()).isEqualTo(StreakRewards.TYPE_CHALLENGE_STREAK);
        assertThat(stored.getBonusXp()).isEqualTo(5);
        assertThat(stored.getBonusCoins()).isZero();
    }

    @Test
    void normalChallengeStreakStillPaysItsCoins() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.NORMAL),
                AcademicResultStatus.PASSED);

        assertThat(rewards.totalBonusCoins()).isEqualTo(10);
        assertThat(rewards.totalBonusXp()).isEqualTo(5);
        assertThat(storedClaim().getBonusCoins()).isEqualTo(10);
    }

    @Test
    void llmDailyGoalKeepsTheBonusXpButPaysNoCoins() {
        givenSettings(new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 1, 50, 100),
                dailyStreakOff(),
                challengeStreakOff()));

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).singleElement().satisfies(claim -> {
            assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_DAILY_GOAL);
            assertThat(claim.bonusXp()).isEqualTo(50);
            assertThat(claim.bonusCoins()).isZero();
        });
        assertThat(storedClaim().getClaimDate()).isEqualTo(LocalDate.of(2026, 10, 22));
        assertThat(storedClaim().getBonusCoins()).isZero();
    }

    @Test
    void llmDailyStreakKeepsTheBonusXpButPaysNoCoins() {
        givenSettings(new StreakSettings(ZONE,
                dailyGoalOff(),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 1, 20, 40, 10, 5, 30),
                challengeStreakOff()));

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).singleElement().satisfies(claim -> {
            assertThat(claim.type()).isEqualTo(StreakRewards.TYPE_DAILY_STREAK);
            assertThat(claim.bonusXp()).isEqualTo(20);
            assertThat(claim.bonusCoins()).isZero();
        });
    }

    @Test
    void llmClaimsEveryBonusAtOnceWithoutAnyCoin() {
        givenSettings(new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 1, 50, 100),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 1, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(true, 1, 5, 10, 5, 1, 20)));

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).extracting(StreakRewards.Claim::type).containsExactly(
                StreakRewards.TYPE_DAILY_GOAL, StreakRewards.TYPE_DAILY_STREAK, StreakRewards.TYPE_CHALLENGE_STREAK);
        assertThat(rewards.claims()).extracting(StreakRewards.Claim::bonusCoins).containsOnly(0);
        assertThat(rewards.totalBonusXp()).isEqualTo(75);
    }

    @Test
    void llmDoesNotTakeACoinsOnlyDailyGoalSoANormalChallengeCanStillClaimIt() {
        givenSettings(new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 1, 0, 100),
                dailyStreakOff(),
                challengeStreakOff()));

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).isEmpty();
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void llmDoesNotClaimACoinsOnlyChallengeStreak() {
        givenSettings(challengeStreakOnly(0, 10));
        givenTwoPassedChallengesBefore();

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.claims()).isEmpty();
        assertThat(rewards.counters().challengeStreakCount()).isEqualTo(3);
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void llmKeepsTheStreakBoostPercentages() {
        givenSettings(new StreakSettings(ZONE,
                dailyGoalOff(),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 1, 20, 40, 1, 5, 30),
                new StreakSettings.ChallengeStreak(true, 1, 5, 10, 1, 2, 20)));

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);

        assertThat(rewards.counters().dailyBoostPercent()).isEqualTo(5);
        assertThat(rewards.counters().challengeBoostPercent()).isEqualTo(2);
    }

    @Test
    void failedLlmClaimsNothing() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();

        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.FAILED);

        assertThat(rewards.claims()).isEmpty();
        verify(claims, never()).insertIfAbsent(any());
    }

    @Test
    void simulatingAnLlmGradeChangeShowsNoCoinsAndWritesNothing() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();
        AttemptEntity llm = attempt(ChallengeCategory.LLM);
        when(snapshots.findById(llm.getId())).thenReturn(Optional.empty());

        StreakRewards rewards = service.simulate(llm, AcademicResultStatus.PASSED);

        assertThat(rewards.totalBonusXp()).isEqualTo(5);
        assertThat(rewards.totalBonusCoins()).isZero();
        verify(claims, never()).insertIfAbsent(any());
        verify(snapshots, never()).upsert(any());
    }

    @Test
    void rectifyingAFailedLlmIntoPassedClaimsItsStreakWithoutCoins() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();
        AttemptEntity llm = attempt(ChallengeCategory.LLM);
        when(snapshots.findById(llm.getId())).thenReturn(Optional.empty());
        when(results.findByAttemptId(llm.getId())).thenReturn(Optional.of(
                AttemptResultEntity.builder().status(AcademicResultStatus.FAILED).build()));

        StreakRewards rewards = service.recomputeAndReplace(llm, AcademicResultStatus.PASSED);

        assertThat(rewards.totalBonusXp()).isEqualTo(5);
        assertThat(rewards.totalBonusCoins()).isZero();
        assertThat(storedClaim().getBonusCoins()).isZero();
        verify(claims).deleteByAttemptId(llm.getId());
    }

    @Test
    void theReportedLlmOutcomeEndsWithTheStreakXpAndNoCoins() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();
        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.LLM), AcademicResultStatus.PASSED);
        AttemptOutcomeCalculator.Outcome llmBase = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("90.00"), AcademicResultStatus.PASSED, new BigDecimal("0.00"), 18,
                new ExperienceBreakdown(18, List.of(new ExperienceBreakdown.Row("base", new BigDecimal("18.00"))),
                        List.of()));

        AttemptOutcomeCalculator.Outcome outcome = new AttemptOutcomeCalculator(new AttemptRewardRules())
                .applyStreaks(llmBase, rewards);

        assertThat(outcome.coins()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(outcome.experience()).isEqualTo(23);
        assertThat(outcome.experienceBreakdown().modifiers())
                .filteredOn(modifier -> ExperienceBreakdown.CHALLENGE_STREAK.equals(modifier.type()))
                .singleElement()
                .satisfies(modifier -> {
                    assertThat(modifier.bonusXp()).isEqualTo(5);
                    assertThat(modifier.bonusCoins()).isEqualByComparingTo(BigDecimal.ZERO);
                });
        assertThat(outcome.experienceBreakdown().totalCoinsAwarded()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void theSameNormalOutcomeStillAddsTheStreakCoins() {
        givenSettings(challengeStreakOnly(5, 10));
        givenTwoPassedChallengesBefore();
        StreakRewards rewards = service.evaluateAndClaim(attempt(ChallengeCategory.NORMAL),
                AcademicResultStatus.PASSED);
        AttemptOutcomeCalculator.Outcome normalBase = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("90.00"), AcademicResultStatus.PASSED, new BigDecimal("20.00"), 18,
                new ExperienceBreakdown(18, List.of(new ExperienceBreakdown.Row("base", new BigDecimal("18.00"))),
                        List.of()));

        AttemptOutcomeCalculator.Outcome outcome = new AttemptOutcomeCalculator(new AttemptRewardRules())
                .applyStreaks(normalBase, rewards);

        assertThat(outcome.coins()).isEqualByComparingTo("30.00");
        assertThat(outcome.experience()).isEqualTo(23);
    }

    private void givenSettings(StreakSettings settings) {
        when(settingsProvider.settingsFor(COHORT_ID, ORG_ID)).thenReturn(settings);
        when(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(eq(COHORT_ID), eq(STUDENT_ID), any(), any()))
                .thenReturn(false);
    }

    private void givenTwoPassedChallengesBefore() {
        when(attempts.findGradedHistoryForStreaks(COHORT_ID, STUDENT_ID)).thenReturn(List.of(
                new HistoryItem(UUID.randomUUID(), CHALLENGE_1, LocalDateTime.of(2026, 10, 22, 10, 0)),
                new HistoryItem(UUID.randomUUID(), CHALLENGE_2, LocalDateTime.of(2026, 10, 22, 11, 0))));
    }

    private StudentStreakClaimEntity storedClaim() {
        ArgumentCaptor<StudentStreakClaimEntity> captor = ArgumentCaptor.forClass(StudentStreakClaimEntity.class);
        verify(claims).insertIfAbsent(captor.capture());
        return captor.getValue();
    }

    private static AttemptEntity attempt(ChallengeCategory category) {
        return AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(CHALLENGE_3)
                .courseId(COHORT_ID)
                .studentId(STUDENT_ID)
                .organizationId(ORG_ID)
                .category(category)
                .submittedAt(NOON)
                .build();
    }

    private static StreakSettings challengeStreakOnly(int bonusXp, int bonusCoins) {
        return new StreakSettings(ZONE, dailyGoalOff(), dailyStreakOff(),
                new StreakSettings.ChallengeStreak(true, 3, bonusXp, bonusCoins, 5, 1, 20));
    }

    private static StreakSettings.DailyGoal dailyGoalOff() {
        return new StreakSettings.DailyGoal(false, 3, 50, 100);
    }

    private static StreakSettings.DailyStreak dailyStreakOff() {
        return new StreakSettings.DailyStreak(false, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30);
    }

    private static StreakSettings.ChallengeStreak challengeStreakOff() {
        return new StreakSettings.ChallengeStreak(false, 3, 5, 10, 5, 1, 20);
    }

    private record HistoryItem(UUID attemptId, UUID challengeId, LocalDateTime submittedAt)
            implements AttemptRepository.GradedAttemptHistoryItem {
        @Override public UUID getAttemptId() { return attemptId; }
        @Override public UUID getChallengeId() { return challengeId; }
        @Override public LocalDateTime getSubmittedAt() { return submittedAt; }
        @Override public LocalDateTime getCompletedAt() { return null; }
        @Override public AcademicResultStatus getStatus() { return AcademicResultStatus.PASSED; }
        @Override public ChallengeCategory getCategory() { return ChallengeCategory.NORMAL; }
    }
}
