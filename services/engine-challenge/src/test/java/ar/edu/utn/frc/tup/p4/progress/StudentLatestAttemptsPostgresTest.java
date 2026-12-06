package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.StudentLatestAttemptRow;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** PostgreSQL verification of latest-attempt paging and challenge tracking summary queries. */
@SpringBootTest(classes = ProgressWebFixture.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StudentLatestAttemptsPostgresTest {
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(StudentLatestAttemptsPostgresTest.class);
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 4, 10, 0);
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final List<String> ALL_STATUSES =
            Arrays.stream(AttemptStatus.values()).map(AttemptStatus::name).toList();

    @Autowired private AttemptRepository attempts;
    @Autowired private AttemptResultRepository results;
    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private JdbcTemplate jdbc;

    private UUID challengeId;
    private UUID versionId;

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
        jdbc.execute("TRUNCATE attempt_result, attempt, challenge_version, challenge CASCADE");
        challengeId = UUID.randomUUID();
        versionId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().id(challengeId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).authorId(AUTHOR)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(AUTHOR).createdAt(BASE).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .versionNumber(1).title("Tracking query").difficulty(ChallengeDifficulty.MEDIUM).retries(5)
                .approvalThreshold(60).mandatory(true).createdBy(AUTHOR).createdAt(BASE).build());
    }

    @Test
    void selectsLatestAttemptPerStudentFiltersSortsPagesAndSummarizesInPostgres() {
        UUID sPassedHigh = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID sPassedLow = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID sPending = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID sPreparing = UUID.fromString("00000000-0000-0000-0000-000000000004");
        UUID sRecovery = UUID.fromString("00000000-0000-0000-0000-000000000005");
        UUID sClosed = UUID.fromString("00000000-0000-0000-0000-000000000006");

        // sPassedHigh: #1 FAILED (higher startedAt), #2 COMPLETED (higher attemptNumber wins) with score 92.
        saveAttempt(UUID.randomUUID(), sPassedHigh, 1, AttemptStatus.FAILED, BASE.plusHours(5), null, BASE.plusHours(6));
        AttemptEntity highLatest = saveAttempt(UUID.randomUUID(), sPassedHigh, 2, AttemptStatus.COMPLETED,
                BASE, null, BASE.plusMinutes(30));
        saveResult(highLatest, "92.00", AcademicResultStatus.PASSED, null);

        // sPassedLow: #1 COMPLETED with score 45, plus a soft-deleted #2 that must be ignored.
        AttemptEntity lowLatest = saveAttempt(UUID.randomUUID(), sPassedLow, 1, AttemptStatus.COMPLETED,
                BASE.plusHours(1), null, BASE.plusHours(2));
        saveResult(lowLatest, "45.00", AcademicResultStatus.FAILED, null);
        AttemptEntity deleted = saveAttempt(UUID.randomUUID(), sPassedLow, 2, AttemptStatus.STARTED,
                BASE.plusHours(6), null, null);
        deleted.setDeletedAt(BASE.plusHours(7));
        attempts.saveAndFlush(deleted);

        // sPending: #1 COMPLETED then #2 PENDING_MANUAL -> latest is PENDING_MANUAL, count = 2.
        saveAttempt(UUID.randomUUID(), sPending, 1, AttemptStatus.COMPLETED, BASE, null, BASE.plusMinutes(10));
        AttemptEntity pendingLatest = saveAttempt(UUID.randomUUID(), sPending, 2, AttemptStatus.PENDING_MANUAL,
                BASE.plusHours(2), BASE.plusHours(3), null);

        // sPreparing: unnumbered COMPLETED vs PROVISIONING with null startedAt -> preparing wins.
        saveAttempt(UUID.randomUUID(), sPreparing, null, AttemptStatus.COMPLETED, BASE.plusHours(4), null,
                BASE.plusHours(5));
        AttemptEntity preparingLatest = saveAttempt(UUID.randomUUID(), sPreparing, 1, AttemptStatus.PROVISIONING,
                null, null, null);

        // sRecovery: #1 FAILED then unnumbered RECOVERY STARTED later -> RECOVERY wins.
        saveAttempt(UUID.randomUUID(), sRecovery, 1, AttemptStatus.FAILED, BASE, null, BASE.plusMinutes(20));
        AttemptEntity recoveryLatest = saveAttempt(UUID.randomUUID(), sRecovery, null, AttemptStatus.STARTED,
                BASE.plusHours(3), null, null);

        // sClosed: FAILED with closureReason=TIMEOUT (even with a score row, sorts as ungraded).
        AttemptEntity closedLatest = saveAttempt(UUID.randomUUID(), sClosed, 1, AttemptStatus.FAILED,
                BASE.plusMinutes(45), null, BASE.plusHours(1));
        closedLatest.setClosureReason("TIMEOUT");
        attempts.saveAndFlush(closedLatest);
        saveResult(closedLatest, "100.00", AcademicResultStatus.PASSED, null);

        var allByScoreDesc = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "score_desc", PageRequest.of(0, 10));
        assertThat(allByScoreDesc.getTotalElements()).isEqualTo(6);
        assertThat(allByScoreDesc.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sPassedHigh, sPassedLow, sPending, sPreparing, sRecovery, sClosed);

        var byStudent = allByScoreDesc.getContent().stream()
                .collect(Collectors.toMap(StudentLatestAttemptRow::getStudentId, row -> row));
        assertThat(byStudent.get(sPassedHigh).getAttemptId()).isEqualTo(highLatest.getId());
        assertThat(byStudent.get(sPassedHigh).getAttemptCount()).isEqualTo(2);
        assertThat(byStudent.get(sPassedLow).getAttemptCount()).isEqualTo(1);
        assertThat(byStudent.get(sPending).getAttemptId()).isEqualTo(pendingLatest.getId());
        assertThat(byStudent.get(sPreparing).getAttemptId()).isEqualTo(preparingLatest.getId());
        assertThat(byStudent.get(sRecovery).getAttemptId()).isEqualTo(recoveryLatest.getId());

        // Score ASC still leaves ungraded and closed-with-reason last.
        var allByScoreAsc = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "score_asc", PageRequest.of(0, 10));
        assertThat(allByScoreAsc.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sPassedLow, sPassedHigh, sPending, sPreparing, sRecovery, sClosed);

        // Status order: solving (sPreparing, sRecovery) -> pending (sPending) -> completed -> failed.
        var byStatus = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "status", PageRequest.of(0, 10));
        assertThat(byStatus.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sPreparing, sRecovery, sPending, sPassedHigh, sPassedLow, sClosed);

        // Default started_at_desc puts null startedAt (sPreparing) last and pages accurately.
        var page0 = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "started_at_desc", PageRequest.of(0, 2));
        var page2 = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "started_at_desc", PageRequest.of(2, 2));
        var beyond = attempts.findStudentLatestAttempts(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, ALL_STATUSES, "started_at_desc", PageRequest.of(5, 2));
        assertThat(page0.getTotalElements()).isEqualTo(6);
        assertThat(page0.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sRecovery, sPending);
        assertThat(page2.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sPassedHigh, sPreparing);
        assertThat(beyond.getTotalElements()).isEqualTo(6);
        assertThat(beyond.getContent()).isEmpty();

        // Student-scoped query with status filter on latest attempt.
        var scoped = attempts.findStudentLatestAttemptsForStudents(TestOrganizations.TEST_ORGANIZATION, COURSE,
                challengeId, List.of(sPassedHigh, sPending), List.of("COMPLETED"), "started_at_desc",
                PageRequest.of(0, 10));
        assertThat(scoped.getTotalElements()).isEqualTo(1);
        assertThat(scoped.getContent()).extracting(StudentLatestAttemptRow::getStudentId)
                .containsExactly(sPassedHigh);

        // Summary buckets each student once by latest attempt.
        var summary = attempts.summarizeChallengeTracking(TestOrganizations.TEST_ORGANIZATION, COURSE, challengeId);
        assertThat(summary.getStudentsWithAttempts()).isEqualTo(6);
        assertThat(summary.getSolving()).isEqualTo(2);
        assertThat(summary.getPending()).isEqualTo(1);
        assertThat(summary.getFinished()).isEqualTo(3);
    }

    private AttemptEntity saveAttempt(UUID id, UUID studentId, Integer number, AttemptStatus status,
            LocalDateTime startedAt, LocalDateTime submittedAt, LocalDateTime completedAt) {
        return attempts.saveAndFlush(AttemptEntity.builder().id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).studentId(studentId)
                .challengeId(challengeId).challengeVersionId(versionId).courseId(COURSE)
                .category(number == null ? ChallengeCategory.RECOVERY : ChallengeCategory.NORMAL)
                .attemptNumber(number).status(status).authorizationRef("auth-" + id)
                .startedAt(startedAt).submittedAt(submittedAt).completedAt(completedAt)
                .createdBy(studentId).createdAt(BASE).build());
    }

    private void saveResult(AttemptEntity attempt, String score, AcademicResultStatus verdict, LocalDateTime deletedAt) {
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID())
                .attemptId(attempt.getId()).status(verdict).score(new BigDecimal(score))
                .idempotencyKey("key-" + attempt.getId()).createdBy(attempt.getStudentId())
                .createdAt(BASE).deletedAt(deletedAt).build());
    }
}
