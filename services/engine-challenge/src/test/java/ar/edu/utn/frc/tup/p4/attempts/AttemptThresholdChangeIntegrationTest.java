package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false",
        "app.practical-challenge.reconciliation.enabled=false",
        "app.theoretical-challenge.reconciliation.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptThresholdChangeIntegrationTest {
    private static final UUID PROFESSOR = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptThresholdChangeIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    /** The daily streak asks Courses through the gateway; this scenario is about grading only. */
    @TestConfiguration(proxyBeanMethods = false)
    static class NoDailyStreak {
        @Bean
        @Primary
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }

    @Autowired AttemptFactTransitions transitions;
    @Autowired ChallengeEditing editing;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired OutboxEventRepository outbox;
    @Autowired JdbcTemplate jdbc;

    /** Editing validates the settings against the platform parameters, which live in Courses. */
    @MockitoBean CourseParametersProvider parameters;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE attempt, challenge_version, challenge CASCADE");
        when(parameters.current()).thenReturn(new CourseParameters(Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null));
    }

    @Test
    void thresholdChangeDoesNotRegradePinnedAttempts() {
        UUID challengeId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        createChallenge(challengeId, oldVersionId);

        UUID finishedBeforeEdit = started(UUID.randomUUID(), challengeId, oldVersionId).getId();
        complete(finishedBeforeEdit, challengeId, oldVersionId, new BigDecimal("86"));
        String beforePayload = payloadOf(finishedBeforeEdit);

        UUID studentA = UUID.randomUUID();
        AttemptEntity pinned = started(studentA, challengeId, oldVersionId);
        AttemptEntity oldBoundary = started(UUID.randomUUID(), challengeId, oldVersionId);
        ChallengeVersionEntity oldVersion = versions.findById(oldVersionId).orElseThrow();

        editing.update(challengeId, new ChallengeUpdateRequest("Threshold", null, "MEDIUM", 0, 50,
                null, null, null, 1), new CurrentUser(PROFESSOR, false,
                TestOrganizations.TEST_ORGANIZATION));
        ChallengeEntity edited = challenges.findById(challengeId).orElseThrow();
        ChallengeVersionEntity newVersion = versions.findByChallengeIdAndVersionNumber(challengeId,
                edited.getCurrentVersion()).orElseThrow();
        assertThat(newVersion.getId()).isNotEqualTo(oldVersionId);
        assertThat(oldVersion.getApprovalThreshold()).isEqualTo(60);
        assertThat(oldVersion.getThresholdInclusive()).isFalse();
        assertThat(pinned.getChallengeVersionId()).isEqualTo(oldVersionId);

        complete(pinned.getId(), challengeId, oldVersionId, new BigDecimal("55"));
        assertThat(results.findByAttemptId(pinned.getId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.FAILED);
        assertThat(payloadOf(pinned.getId())).contains("\"approval_threshold\":60");
        complete(oldBoundary.getId(), challengeId, oldVersionId, new BigDecimal("60"));
        assertThat(results.findByAttemptId(oldBoundary.getId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("60.00");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });

        AttemptEntity boundary = started(UUID.randomUUID(), challengeId, newVersion.getId());
        complete(boundary.getId(), challengeId, newVersion.getId(), new BigDecimal("50"));
        assertThat(results.findByAttemptId(boundary.getId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(payloadOf(boundary.getId())).contains("\"approval_threshold\":50");

        assertThat(results.findByAttemptId(finishedBeforeEdit).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(payloadOf(finishedBeforeEdit)).isEqualTo(beforePayload);
    }

    private void createChallenge(UUID id, UUID versionId) {
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .authorId(PROFESSOR).createdBy(PROFESSOR).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(id).versionNumber(1)
                .title("Threshold").difficulty(ChallengeDifficulty.MEDIUM).contentReference("material")
                .retries(0).approvalThreshold(60).thresholdInclusive(false).maxScore(100)
                .createdBy(PROFESSOR).createdAt(now).build());
    }

    private AttemptEntity started(UUID student, UUID challengeId, UUID versionId) {
        LocalDateTime now = LocalDateTime.now();
        return attempts.saveAndFlush(AttemptEntity.builder().id(UUID.randomUUID())
                .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(student).challengeId(challengeId)
                .challengeVersionId(versionId).courseId(COURSE).createdBy(student).category(ChallengeCategory.NORMAL)
                .effectiveRetries(0).rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.STARTED).startedAt(now).expiresAt(now.plusHours(1)).createdAt(now).updatedAt(now).build());
    }

    private void complete(UUID attemptId, UUID challengeId, UUID versionId, BigDecimal score) {
        transitions.applyFinalization(UUID.randomUUID(), attemptId, Instant.now(), ChallengeType.THEORETICAL);
        transitions.correctAttempt(UUID.randomUUID(), attemptId, new CorrectionFact("COMPLETED", score), ChallengeType.THEORETICAL);
    }

    private String payloadOf(UUID attemptId) {
        List<OutboxEventEntity> events = businessEvents(outbox.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        return events.get(0).getPayload();
    }
}
