package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptStreakSnapshotRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Concurrency test for streak evaluation using real PostgreSQL with Testcontainers.
 *
 * <p>Proves that two simultaneous attempt closures for the same student in the same cohort
 * neither lose nor duplicate daily goal or daily streak claims thanks to {@code pg_advisory_xact_lock}
 * and the conflict-safe unique index.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "app.marketplace.copy.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StreakConcurrencyIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("streak_concurrency")
            .withUsername("challenge")
            .withPassword("challenge");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    @TestConfiguration
    static class ConcurrencyStreakTestConfiguration {
        @Bean
        @Primary
        CourseStreakSettingsClient streakSettingsClient() {
            return (courseCohortId, organizationId) -> new StreakSettings(
                    ZoneId.of("America/Argentina/Cordoba"),
                    new StreakSettings.DailyGoal(true, 2, 50, 100),
                    new StreakSettings.DailyStreak(
                            true, StreakSettings.DayRule.ANY_PASSED, 2, 20, 40, 5, 2, 20),
                    new StreakSettings.ChallengeStreak(
                            true, 2, 5, 10, 5, 1, 20));
        }
    }

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();

    @Autowired
    private StreakService streakService;
    @Autowired
    private AttemptRepository attemptRepository;
    @Autowired
    private AttemptResultRepository resultRepository;
    @Autowired
    private StudentStreakClaimRepository claimRepository;
    @Autowired
    private AttemptStreakSnapshotRepository snapshotRepository;
    @Autowired
    private ChallengeRepository challengeRepository;
    @Autowired
    private ChallengeVersionRepository versionRepository;

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentClosuresForSameStudentDoNotLoseOrDuplicateClaims() throws Exception {
        UUID authorId = UUID.randomUUID();

        // Previous day passed challenge to set up daily streak
        ChallengeEntity challengePrior = createChallenge(authorId);
        ChallengeVersionEntity versionPrior = createVersion(challengePrior, authorId);
        AttemptEntity priorAttempt = createAttempt(
                challengePrior, versionPrior, LocalDateTime.of(2026, 10, 21, 14, 0));
        saveResult(priorAttempt, AcademicResultStatus.PASSED);

        // Two challenges submitted today concurrently
        ChallengeEntity challenge1 = createChallenge(authorId);
        ChallengeVersionEntity version1 = createVersion(challenge1, authorId);
        AttemptEntity attempt1 = createAttempt(
                challenge1, version1, LocalDateTime.of(2026, 10, 22, 10, 0));
        saveResult(attempt1, AcademicResultStatus.PASSED);

        ChallengeEntity challenge2 = createChallenge(authorId);
        ChallengeVersionEntity version2 = createVersion(challenge2, authorId);
        AttemptEntity attempt2 = createAttempt(
                challenge2, version2, LocalDateTime.of(2026, 10, 22, 11, 0));
        saveResult(attempt2, AcademicResultStatus.PASSED);

        CountDownLatch startGate = new CountDownLatch(1);
        Callable<StreakRewards> task1 = () -> {
            startGate.await(5, TimeUnit.SECONDS);
            return streakService.evaluateAndClaim(attempt1, AcademicResultStatus.PASSED);
        };
        Callable<StreakRewards> task2 = () -> {
            startGate.await(5, TimeUnit.SECONDS);
            return streakService.evaluateAndClaim(attempt2, AcademicResultStatus.PASSED);
        };

        Future<StreakRewards> future1 = executor.submit(task1);
        Future<StreakRewards> future2 = executor.submit(task2);
        startGate.countDown();

        StreakRewards rewards1 = future1.get(10, TimeUnit.SECONDS);
        StreakRewards rewards2 = future2.get(10, TimeUnit.SECONDS);

        assertThat(rewards1).isNotNull();
        assertThat(rewards2).isNotNull();

        // Both snapshots must be recorded
        assertThat(snapshotRepository.findById(attempt1.getId())).isPresent();
        assertThat(snapshotRepository.findById(attempt2.getId())).isPresent();

        // Daily goal must be claimed exactly once across both attempts
        List<StudentStreakClaimEntity> allClaims = new ArrayList<>();
        allClaims.addAll(claimRepository.findByAttemptId(attempt1.getId()));
        allClaims.addAll(claimRepository.findByAttemptId(attempt2.getId()));

        long dailyGoalClaims = allClaims.stream()
                .filter(claim -> StreakRewards.TYPE_DAILY_GOAL.equals(claim.getType()))
                .count();
        assertThat(dailyGoalClaims).as("daily goal claimed exactly once").isEqualTo(1);

        long dailyStreakClaims = allClaims.stream()
                .filter(claim -> StreakRewards.TYPE_DAILY_STREAK.equals(claim.getType()))
                .count();
        assertThat(dailyStreakClaims).as("daily streak claimed exactly once").isEqualTo(1);
    }

    private ChallengeEntity createChallenge(UUID authorId) {
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(UUID.randomUUID())
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();
        return challengeRepository.saveAndFlush(challenge);
    }

    private ChallengeVersionEntity createVersion(ChallengeEntity challenge, UUID authorId) {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challenge.getId())
                .versionNumber(1)
                .title("Concurrency Test Version")
                .difficulty(ChallengeDifficulty.BASIC)
                .mandatory(true)
                .retries(0)
                .approvalThreshold(60)
                .changedFields(Set.of())
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();
        return versionRepository.saveAndFlush(version);
    }

    private AttemptEntity createAttempt(
            ChallengeEntity challenge, ChallengeVersionEntity version, LocalDateTime submittedAt) {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .studentId(STUDENT_ID)
                .challengeId(challenge.getId())
                .challengeVersionId(version.getId())
                .courseId(COHORT_ID)
                .status(AttemptStatus.COMPLETED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .attemptNumber(1)
                .authorizationRef("authorization-" + UUID.randomUUID())
                .startedAt(submittedAt.minusMinutes(10))
                .createdAt(submittedAt)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .submittedAt(submittedAt)
                .completedAt(submittedAt.plusMinutes(5))
                .createdBy(STUDENT_ID)
                .build();
        return attemptRepository.saveAndFlush(attempt);
    }

    private void saveResult(AttemptEntity attempt, AcademicResultStatus status) {
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attempt.getId())
                .status(status)
                .score(BigDecimal.valueOf(100))
                .idempotencyKey(UUID.randomUUID().toString())
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.now())
                .build();
        resultRepository.saveAndFlush(result);
    }
}
