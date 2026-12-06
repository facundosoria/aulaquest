package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.progress.service.StreakProgressQueries;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptStreakSnapshotEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.GradedAttemptHistoryItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptStreakSnapshotRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** PostgreSQL equivalence of bounded streak reads and the existing graded-history rules. */
@SpringBootTest(classes = ProgressWebFixture.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StreakProgressRepositoryTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(StreakProgressRepositoryTest.class);
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 10, 30, 12, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T15:00:00Z"), ZoneOffset.UTC);
    private static final ZoneId COHORT_ZONE = ZoneId.of("America/Argentina/Cordoba");

    @Autowired private AttemptRepository attempts;
    @Autowired private AttemptResultRepository results;
    @Autowired private AttemptStreakSnapshotRepository snapshots;
    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private StudentStreakClaimRepository claims;
    @Autowired private CourseAccessClient access;
    @Autowired private CourseStreakSettingsProvider settings;
    @Autowired private StreakService streaks;
    @Autowired private JdbcTemplate jdbc;
    private UUID challengeId;
    private UUID versionId;
    private int number;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE attempt, challenge_version, challenge CASCADE");
        createChallenge();
    }

    private void createChallenge() {
        challengeId = UUID.randomUUID();
        versionId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().id(challengeId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).authorId(STUDENT)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT).createdAt(BASE).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .versionNumber(1).title("Streak query").difficulty(ChallengeDifficulty.MEDIUM).retries(20)
                .approvalThreshold(60).mandatory(true).createdBy(STUDENT).createdAt(BASE).build());
    }

    @Test
    void countsDistinctChallengesAtCohortDayBoundariesWithoutMovingDeferredGrades() {
        attempt(UUID.randomUUID(), "2026-10-30T02:59:59", null);
        attempt(UUID.randomUUID(), "2026-10-30T03:00:00", null);
        attempt(UUID.randomUUID(), "2026-10-31T02:59:59", null);
        attempt(UUID.randomUUID(), "2026-10-31T03:00:00", null);
        AttemptEntity deferred = attempt(UUID.randomUUID(), "2026-10-30T02:00:00", "2026-10-30T14:00:00");
        snapshot(deferred, 7);
        when(access.belongsToOrganization(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(settings.settingsFor(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(new StreakSettings(
                COHORT_ZONE, new StreakSettings.DailyGoal(true, 3, 50, 100),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 3, 20, 40, 10, 5, 30),
                new StreakSettings.ChallengeStreak(true, 3, 5, 10, 5, 1, 20)));
        when(streaks.storedCountersOf(any())).thenReturn(Map.of(deferred.getId(), new StreakCounters(1, 7, 7, 0, 0)));
        var response = new StreakProgressQueries(access, settings, attempts, claims, streaks, CLOCK, false)
                .getStreakProgress(TestOrganizations.TEST_ORGANIZATION, COURSE, STUDENT);
        assertThat(response.dailyGoal().passedToday()).isEqualTo(1);
        assertThat(response.daily().days()).isEqualTo(7);
        assertEquivalent(CLOCK, COHORT_ZONE);
    }

    @Test
    void preservesSuppressionAnnulmentDeletionCategoryAndVerdictRules() {
        AttemptEntity valid = attempt(UUID.randomUUID(), "2026-10-30T12:00:00", null);
        snapshot(valid, 1);
        createChallenge();
        AttemptEntity suppressed = attempt(UUID.randomUUID(), "2026-10-30T13:00:00", null);
        suppressed.setRewardsSuppressed(true);
        attempts.saveAndFlush(suppressed);
        snapshot(suppressed, 2);
        createChallenge();
        AttemptEntity annulled = attempt(UUID.randomUUID(), "2026-10-30T14:00:00", null);
        annulled.setStatus(AttemptStatus.FAILED);
        annulled.setClosureReason("CANCELLED");
        attempts.saveAndFlush(annulled);
        snapshot(annulled, 3);
        createChallenge();
        AttemptEntity deleted = attempt(UUID.randomUUID(), "2026-10-30T15:00:00", null);
        deleted.setDeletedAt(BASE);
        attempts.saveAndFlush(deleted);
        snapshot(deleted, 4);
        createChallenge();
        AttemptEntity recovery = attempt(UUID.randomUUID(), "2026-10-30T16:00:00", null);
        recovery.setCategory(ChallengeCategory.RECOVERY);
        attempts.saveAndFlush(recovery);
        snapshot(recovery, 5);
        createChallenge();
        AttemptEntity deletedResult = attempt(UUID.randomUUID(), "2026-10-30T17:00:00", null);
        AttemptResultEntity result = results.findByAttemptId(deletedResult.getId()).orElseThrow();
        result.setDeletedAt(BASE);
        results.saveAndFlush(result);
        snapshot(deletedResult, 6);
        createChallenge();
        AttemptEntity failed = attempt(UUID.randomUUID(), "2026-10-30T18:00:00", null);
        result = results.findByAttemptId(failed.getId()).orElseThrow();
        result.setStatus(AcademicResultStatus.FAILED);
        results.saveAndFlush(result);
        snapshot(failed, 8);
        assertThat(attempts.findLatestStreakSnapshotAttempt(COURSE, STUDENT)).contains(failed.getId());
        assertThat(attempts.countDistinctPassedChallengesForStreaks(COURSE, STUDENT, BASE.minusHours(9), BASE.plusHours(15)))
                .isEqualTo(1);
        assertEquivalent(CLOCK, COHORT_ZONE);
    }

    @Test
    void ordersTiesBySignedUuidHalvesAndSkipsAttemptsWithoutSnapshots() {
        UUID negativeMost = UUID.fromString("ffffffff-ffff-ffff-7fff-ffffffffffff");
        UUID negativeLeast = UUID.fromString("7fffffff-ffff-ffff-ffff-ffffffffffff");
        UUID latest = UUID.fromString("7fffffff-ffff-ffff-7fff-ffffffffffff");
        for (UUID id : Set.of(negativeMost, negativeLeast, latest)) {
            snapshot(attempt(id, "2026-10-30T12:00:00", null), 1);
        }
        attempt(UUID.randomUUID(), "2026-10-30T19:00:00", null);
        assertThat(attempts.findLatestStreakSnapshotAttempt(COURSE, STUDENT)).contains(latest);
        assertEquivalent(CLOCK, COHORT_ZONE);
    }

    @Test
    void ordersByCompletionWithSubmissionFallback() {
        AttemptEntity deferred = attempt(UUID.randomUUID(), "2026-10-30T09:00:00", "2026-10-30T14:00:00");
        snapshot(deferred, 1);
        snapshot(attempt(UUID.randomUUID(), "2026-10-30T13:15:00", null), 2);
        assertThat(attempts.findLatestStreakSnapshotAttempt(COURSE, STUDENT)).contains(deferred.getId());
        assertEquivalent(CLOCK, COHORT_ZONE);
    }

    private void assertEquivalent(Clock clock, ZoneId cohortZone) {
        var history = attempts.findGradedHistoryForStreaks(COURSE, STUDENT);
        Set<UUID> frozen = snapshots.findAll().stream().map(AttemptStreakSnapshotEntity::getAttemptId).collect(Collectors.toSet());
        var expected = history.stream().filter(row -> frozen.contains(row.getAttemptId()))
                .max(Comparator.comparing((GradedAttemptHistoryItem row) ->
                        (row.getCompletedAt() == null ? row.getSubmittedAt() : row.getCompletedAt())
                                .atZone(clock.getZone()).toInstant()).thenComparing(GradedAttemptHistoryItem::getAttemptId))
                .map(GradedAttemptHistoryItem::getAttemptId);
        assertThat(attempts.findLatestStreakSnapshotAttempt(COURSE, STUDENT)).isEqualTo(expected);
        LocalDate today = LocalDate.now(clock.withZone(cohortZone));
        long passed = history.stream().filter(row -> row.getStatus() == AcademicResultStatus.PASSED)
                .filter(row -> row.getSubmittedAt().atZone(clock.getZone()).toInstant().atZone(cohortZone).toLocalDate().equals(today))
                .map(GradedAttemptHistoryItem::getChallengeId).distinct().count();
        assertThat(attempts.countDistinctPassedChallengesForStreaks(COURSE, STUDENT,
                LocalDateTime.ofInstant(today.atStartOfDay(cohortZone).toInstant(), clock.getZone()),
                LocalDateTime.ofInstant(today.plusDays(1).atStartOfDay(cohortZone).toInstant(), clock.getZone())))
                .isEqualTo((int) passed);
    }

    private AttemptEntity attempt(UUID id, String submitted, String completed) {
        AttemptEntity attempt = attempts.saveAndFlush(AttemptEntity.builder().id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(STUDENT).challengeId(challengeId)
                .challengeVersionId(versionId).courseId(COURSE).category(ChallengeCategory.NORMAL).attemptNumber(++number)
                .status(AttemptStatus.COMPLETED).authorizationRef("auth-" + id).startedAt(BASE.minusDays(300))
                .submittedAt(LocalDateTime.parse(submitted)).completedAt(completed == null ? null : LocalDateTime.parse(completed))
                .createdBy(STUDENT).createdAt(BASE).build());
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(id)
                .status(AcademicResultStatus.PASSED).score(BigDecimal.valueOf(80)).idempotencyKey("key-" + id)
                .createdBy(STUDENT).createdAt(BASE).build());
        return attempt;
    }

    private void snapshot(AttemptEntity attempt, int days) {
        snapshots.saveAndFlush(AttemptStreakSnapshotEntity.builder().attemptId(attempt.getId())
                .dailyStreakDays(days).challengeStreakCount(days).build());
    }
}
