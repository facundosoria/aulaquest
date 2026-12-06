package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StreakProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.GradedAttemptHistoryItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import static org.mockito.Mockito.lenient;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StreakProgressQueriesTest {

    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final ZoneId COHORT_ZONE = ZoneId.of("America/Argentina/Cordoba");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T15:00:00Z"), ZoneOffset.UTC);

    private CourseAccessClient courseAccess;
    private CourseStreakSettingsProvider settingsProvider;
    private AttemptRepository attempts;
    private StudentStreakClaimRepository claims;
    private StreakService streakService;
    private StreakProgressQueries queries;

    private final Map<UUID, StreakCounters> countersByAttempt = new HashMap<>();

    @BeforeEach
    void setUp() {
        courseAccess = mock(CourseAccessClient.class);
        settingsProvider = mock(CourseStreakSettingsProvider.class);
        attempts = mock(AttemptRepository.class);
        claims = mock(StudentStreakClaimRepository.class);
        streakService = mock(StreakService.class);
        lenient().when(streakService.storedCountersOf(any())).thenReturn(countersByAttempt);
        queries = new StreakProgressQueries(courseAccess, settingsProvider, attempts, claims, streakService, CLOCK, true);
    }

    @Test
    void assemblesStoredCountersTodaysPassesAndClaims() {
        UUID latestAttemptId = UUID.randomUUID();
        GradedAttemptHistoryItem yesterday = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-29T23:00:00", AcademicResultStatus.PASSED);
        GradedAttemptHistoryItem repeated = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-30T03:00:00", AcademicResultStatus.PASSED);
        GradedAttemptHistoryItem failed = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-30T13:00:00", AcademicResultStatus.FAILED);
        GradedAttemptHistoryItem passed = row(latestAttemptId, UUID.randomUUID(),
                "2026-10-30T14:00:00", AcademicResultStatus.PASSED);

        stubMemberAndSettings(settings(true, true, true));
        stubHistory(List.of(yesterday, repeated, failed, passed));
        countersByAttempt.put(latestAttemptId, new StreakCounters(2, 12, 6, 5, 1));
        when(claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                COURSE_ID, STUDENT_ID, StreakRewards.TYPE_DAILY_GOAL, LocalDate.of(2026, 10, 30)))
                .thenReturn(Optional.of(mock(StudentStreakClaimEntity.class)));
        when(claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                COURSE_ID, STUDENT_ID, StreakRewards.TYPE_DAILY_STREAK, LocalDate.of(2026, 10, 30)))
                .thenReturn(Optional.empty());

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(result.dailyGoal().passedToday()).isEqualTo(2);
        assertThat(result.dailyGoal().target()).isEqualTo(3);
        assertThat(result.dailyGoal().claimedToday()).isTrue();
        assertThat(result.daily().days()).isEqualTo(12);
        assertThat(result.daily().boostPercent()).isEqualTo(5);
        assertThat(result.daily().claimedToday()).isFalse();
        assertThat(result.daily().nextBoostAtDays()).isEqualTo(20);
        assertThat(result.challenges().count()).isEqualTo(6);
        assertThat(result.challenges().boostPercent()).isEqualTo(1);
        assertThat(result.challenges().nextBoostAtCount()).isEqualTo(10);
    }

    @Test
    void returnsZeroCountersWhenThereIsNoGradedHistory() {
        stubMemberAndSettings(settings(true, true, true));
        stubHistory(List.of());

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(result.dailyGoal().passedToday()).isZero();
        assertThat(result.dailyGoal().claimedToday()).isFalse();
        assertThat(result.daily().days()).isZero();
        assertThat(result.daily().claimedToday()).isFalse();
        assertThat(result.daily().nextBoostAtDays()).isEqualTo(10);
        assertThat(result.challenges().count()).isZero();
        assertThat(result.challenges().nextBoostAtCount()).isEqualTo(5);
        verify(streakService, never()).storedRewardsOf(any());
    }

    @Test
    void returnsZeroCountersWhenTheLatestAttemptHasNoSnapshot() {
        GradedAttemptHistoryItem history = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-30T12:00:00", AcademicResultStatus.FAILED);
        stubMemberAndSettings(settings(true, true, true));
        stubHistory(List.of(history));

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(result.daily().days()).isZero();
        assertThat(result.challenges().count()).isZero();
        assertThat(result.dailyGoal().passedToday()).isZero();
    }

    @Test
    void disablesNextBoostWhenTheStreakIsOffOrCapped() {
        UUID latestAttemptId = UUID.randomUUID();
        GradedAttemptHistoryItem history = row(latestAttemptId, UUID.randomUUID(),
                "2026-10-30T12:00:00", AcademicResultStatus.PASSED);
        stubMemberAndSettings(settings(true, true, true));
        stubHistory(List.of(history));
        countersByAttempt.put(latestAttemptId, new StreakCounters(1, 40, 20, 30, 20));

        StreakProgressResponse capped = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(capped.daily().nextBoostAtDays()).isZero();
        assertThat(capped.challenges().nextBoostAtCount()).isZero();
    }

    @Test
    void usesTheCohortZoneForTodaysPasses() {
        GradedAttemptHistoryItem lateUtc = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-30T02:00:00", AcademicResultStatus.PASSED);
        GradedAttemptHistoryItem cohortToday = row(UUID.randomUUID(), UUID.randomUUID(),
                "2026-10-30T12:00:00", AcademicResultStatus.PASSED);
        stubMemberAndSettings(settings(true, false, false));
        stubHistory(List.of(lateUtc, cohortToday));

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(result.dailyGoal().passedToday()).isEqualTo(1);
        assertThat(result.daily().enabled()).isFalse();
        assertThat(result.daily().nextBoostAtDays()).isZero();
        assertThat(result.challenges().nextBoostAtCount()).isZero();
    }

    @Test
    void deferredGradingAcrossMidnightKeepsSubmissionDay() {
        // Submitted yesterday night 23:55, graded and completed today at 10:00
        UUID deferredAttemptId = UUID.randomUUID();
        GradedAttemptHistoryItem deferredGraded = row(deferredAttemptId, UUID.randomUUID(),
                "2026-10-29T23:55:00", "2026-10-30T10:00:00", AcademicResultStatus.PASSED);

        stubMemberAndSettings(settings(true, true, true));
        stubHistory(List.of(deferredGraded));
        countersByAttempt.put(deferredAttemptId, new StreakCounters(1, 1, 1, 0, 0));

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        // A deferred correction does not move the daily claim to the grading day.
        assertThat(result.dailyGoal().passedToday()).isZero();
    }

    @Test
    void selectsSnapshotFromLatestCompletedAttemptEvenWhenSubmittedEarlier() {
        UUID attemptA = UUID.randomUUID();
        UUID attemptB = UUID.randomUUID();

        // Attempt A submitted at 09:00, graded at 14:00
        GradedAttemptHistoryItem rowA = row(attemptA, UUID.randomUUID(),
                "2026-10-30T09:00:00", "2026-10-30T14:00:00", AcademicResultStatus.PASSED);
        // Attempt B submitted at 10:00, graded at 10:05
        GradedAttemptHistoryItem rowB = row(attemptB, UUID.randomUUID(),
                "2026-10-30T10:00:00", "2026-10-30T10:05:00", AcademicResultStatus.PASSED);

        stubMemberAndSettings(settings(true, true, true));
        // Repository returns history ordered by submittedAt ASC (A first, then B)
        stubHistory(List.of(rowA, rowB));
        countersByAttempt.put(attemptA, new StreakCounters(2, 5, 5, 0, 1));
        countersByAttempt.put(attemptB, new StreakCounters(1, 4, 4, 0, 0));

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        // Latest completion was Attempt A (14:00), so its counters (dailyStreakDays=5) must be selected
        assertThat(result.daily().days()).isEqualTo(5);
        assertThat(result.challenges().boostPercent()).isEqualTo(1);
    }

    @Test
    void hidesACourseFromAnotherOrganizationBeforeReadingSettings() {
        when(courseAccess.belongsToOrganization(COURSE_ID, ORGANIZATION_ID)).thenReturn(false);

        assertThatThrownBy(() -> queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID))
                .isInstanceOf(CourseNotFoundException.class);

        verifyNoInteractions(settingsProvider, attempts, claims, streakService);
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    void rejectsAStudentThatIsNotEnrolledBeforeReadingSettings() {
        when(courseAccess.belongsToOrganization(COURSE_ID, ORGANIZATION_ID)).thenReturn(true);
        when(courseAccess.belongsToStudent(STUDENT_ID, COURSE_ID, ORGANIZATION_ID)).thenReturn(false);

        assertThatThrownBy(() -> queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID))
                .isInstanceOf(CourseAccessDeniedException.class);

        verifyNoInteractions(settingsProvider, attempts, claims, streakService);
    }

    @Test
    void doesNotCallTheEnrollmentRouteWhileTheEnrollmentCheckIsDisabled() {
        queries = new StreakProgressQueries(
                courseAccess, settingsProvider, attempts, claims, streakService, CLOCK, false);
        when(courseAccess.belongsToOrganization(COURSE_ID, ORGANIZATION_ID)).thenReturn(true);
        when(courseAccess.belongsToStudent(STUDENT_ID, COURSE_ID, ORGANIZATION_ID))
                .thenThrow(new CourseServiceUnavailableException());
        when(settingsProvider.settingsFor(eq(COURSE_ID), eq(ORGANIZATION_ID)))
                .thenReturn(settings(true, true, true));
        stubHistory(List.of());

        StreakProgressResponse result = queries.getStreakProgress(ORGANIZATION_ID, COURSE_ID, STUDENT_ID);

        assertThat(result.dailyGoal().passedToday()).isZero();
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }

    private void stubHistory(List<GradedAttemptHistoryItem> history) {
        when(attempts.findLatestStreakSnapshotAttempt(COURSE_ID, STUDENT_ID)).thenAnswer(ignored ->
                history.stream().filter(row -> countersByAttempt.containsKey(row.getAttemptId()))
                        .max(Comparator.comparing((GradedAttemptHistoryItem row) ->
                                row.getCompletedAt() == null ? row.getSubmittedAt() : row.getCompletedAt())
                                .thenComparing(GradedAttemptHistoryItem::getAttemptId))
                        .map(GradedAttemptHistoryItem::getAttemptId));
        when(attempts.countDistinctPassedChallengesForStreaks(
                eq(COURSE_ID), eq(STUDENT_ID), any(), any())).thenAnswer(invocation -> {
                    LocalDateTime start = invocation.getArgument(2);
                    LocalDateTime end = invocation.getArgument(3);
                    return (int) history.stream().filter(row -> row.getStatus() == AcademicResultStatus.PASSED)
                            .filter(row -> !row.getSubmittedAt().isBefore(start) && row.getSubmittedAt().isBefore(end))
                            .map(GradedAttemptHistoryItem::getChallengeId).distinct().count();
                });
    }

    private void stubMemberAndSettings(StreakSettings settings) {
        when(courseAccess.belongsToOrganization(COURSE_ID, ORGANIZATION_ID)).thenReturn(true);
        when(courseAccess.belongsToStudent(STUDENT_ID, COURSE_ID, ORGANIZATION_ID)).thenReturn(true);
        when(settingsProvider.settingsFor(eq(COURSE_ID), eq(ORGANIZATION_ID))).thenReturn(settings);
    }

    private static StreakSettings settings(boolean goal, boolean daily, boolean challenges) {
        return new StreakSettings(
                COHORT_ZONE,
                new StreakSettings.DailyGoal(goal, 3, 50, 100),
                new StreakSettings.DailyStreak(daily, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(challenges, 3, 5, 10, 5, 1, 20));
    }

    private static GradedAttemptHistoryItem row(
            UUID attemptId, UUID challengeId, String submittedAt, AcademicResultStatus status) {
        return row(attemptId, challengeId, submittedAt, null, status);
    }

    private static GradedAttemptHistoryItem row(
            UUID attemptId, UUID challengeId, String submittedAt, String completedAt, AcademicResultStatus status) {
        GradedAttemptHistoryItem row = mock(GradedAttemptHistoryItem.class);
        when(row.getAttemptId()).thenReturn(attemptId);
        when(row.getChallengeId()).thenReturn(challengeId);
        when(row.getSubmittedAt()).thenReturn(LocalDateTime.parse(submittedAt));
        if (completedAt != null) {
            when(row.getCompletedAt()).thenReturn(LocalDateTime.parse(completedAt));
        }
        when(row.getStatus()).thenReturn(status);
        when(row.getCategory()).thenReturn(ChallengeCategory.NORMAL);
        return row;
    }
}
