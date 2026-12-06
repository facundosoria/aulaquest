package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies V154 migration and {@link AttemptRepository#findUnpublishedClosedNodeAttempts}
 * against real PostgreSQL with both {@code null} and non-null {@code studentId} (#614).
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("AttemptResultsPublication PostgreSQL query (issue #614)")
class AttemptResultsPublicationPostgresTest {

    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(AttemptResultsPublicationPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    private static final List<AttemptStatus> PUBLISHABLE_STATUSES =
            List.of(AttemptStatus.COMPLETED, AttemptStatus.FAILED);

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private ChallengeVersionRepository challengeVersionRepository;

    @Autowired
    private AttemptRepository attemptRepository;

    @Test
    @Transactional
    @DisplayName("Queries unpublished closed node attempts on Postgres with null and non-null studentId")
    void queriesUnpublishedClosedNodeAttemptsWithNullAndNonNullStudentId() {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        UUID otherNodeId = UUID.randomUUID();
        UUID studentA = UUID.randomUUID();
        UUID studentB = UUID.randomUUID();

        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 10, 0);
        challengeRepository.saveAndFlush(ChallengeEntity.builder()
                .id(challengeId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .createdBy(authorId)
                .createdAt(now)
                .build());
        challengeVersionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Exam challenge")
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(1)
                .approvalThreshold(60)
                .createdBy(authorId)
                .createdAt(now)
                .build());

        AttemptEntity completedA = saveAttempt(challengeId, versionId, courseId, nodeId, studentA,
                AttemptStatus.COMPLETED, null, null);
        AttemptEntity failedB = saveAttempt(challengeId, versionId, courseId, nodeId, studentB,
                AttemptStatus.FAILED, null, null);
        saveAttempt(challengeId, versionId, courseId, nodeId, studentA,
                AttemptStatus.COMPLETED, Instant.parse("2026-11-23T10:00:00Z"), null);
        saveAttempt(challengeId, versionId, courseId, nodeId, studentA,
                AttemptStatus.COMPLETED, null, LocalDateTime.of(2026, 11, 23, 9, 0));
        saveAttempt(challengeId, versionId, courseId, nodeId, studentA,
                AttemptStatus.PENDING_MANUAL, null, null);
        saveAttempt(challengeId, versionId, courseId, nodeId, studentB,
                AttemptStatus.STARTED, null, null);
        saveAttempt(challengeId, versionId, courseId, otherNodeId, studentA,
                AttemptStatus.COMPLETED, null, null);

        List<AttemptEntity> wholeCourse = attemptRepository.findUnpublishedClosedNodeAttempts(
                TestOrganizations.TEST_ORGANIZATION, courseId, nodeId, challengeId, null, PUBLISHABLE_STATUSES);
        assertThat(wholeCourse)
                .extracting(AttemptEntity::getId)
                .containsExactlyInAnyOrder(completedA.getId(), failedB.getId());

        List<AttemptEntity> onlyStudentA = attemptRepository.findUnpublishedClosedNodeAttempts(
                TestOrganizations.TEST_ORGANIZATION, courseId, nodeId, challengeId, studentA, PUBLISHABLE_STATUSES);
        assertThat(onlyStudentA)
                .extracting(AttemptEntity::getId)
                .containsExactly(completedA.getId());
    }

    private AttemptEntity saveAttempt(
            UUID challengeId,
            UUID versionId,
            UUID courseId,
            UUID nodeId,
            UUID studentId,
            AttemptStatus status,
            Instant resultsPublishedAt,
            LocalDateTime deletedAt) {
        UUID id = UUID.randomUUID();
        return attemptRepository.saveAndFlush(AttemptEntity.builder()
                .id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(courseId)
                .nodeId(nodeId)
                .status(status)
                .isExam(true)
                .correctionIdempotencyKey(id.toString())
                .resultsPublishedAt(resultsPublishedAt)
                .deletedAt(deletedAt)
                .createdBy(studentId)
                .createdAt(LocalDateTime.of(2026, 11, 23, 10, 0))
                .build());
    }
}
