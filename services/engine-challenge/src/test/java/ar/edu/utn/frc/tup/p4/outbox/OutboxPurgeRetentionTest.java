package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;

/** Purge keeps closures referenced by a recorded Accounting outcome and removes the rest. */
@SpringBootTest(classes = OutboxPurgeRetentionTest.Persistence.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxPurgeRetentionTest {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 9, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(OutboxPurgeRetentionTest.class);

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptLiquidationRejectionRepository rejections;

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
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt_liquidation_confirmation, attempt_liquidation_rejection, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    @Transactional
    void purgeKeepsClosuresBeforeAndAfterTheirFinancialResponse() {
        UUID pending = closedAttempt("CHALLENGE_COMPLETED", NOW.minusDays(20));
        UUID aborted = closedAttempt("CHALLENGE_ABORTED", NOW.minusDays(20));
        UUID pendingId = closureOf(pending);
        UUID abortedId = closureOf(aborted);
        assertThat(outbox.findTerminalEventIdsForPurge(TestOrganizations.TEST_ORGANIZATION,
                List.of(OutboxEventStatus.PUBLISHED), NOW.plusDays(1), PageRequest.of(0, 10))).isEmpty();
        assertThat(outbox.deleteTerminalEventsByIds(List.of(pendingId, abortedId),
                List.of(OutboxEventStatus.PUBLISHED))).isZero();
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), pendingId, pending, Instant.now()));
        assertThat(outbox.findById(pendingId)).isPresent();
        assertThat(outbox.findById(abortedId)).isPresent();
        UUID disposable = UUID.randomUUID();
        OutboxEventEntity event = OutboxEventEntity.builder().id(disposable)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).aggregateType("AttemptTimeout")
                .aggregateId(pending).eventType("ATTEMPT_EXPIRED").payload("{}")
                .status(OutboxEventStatus.CANCELLED).createdBy(STUDENT_ID).createdAt(NOW.minusDays(20)).build();
        outbox.saveAndFlush(event);
        assertThat(outbox.findTerminalEventIdsForPurge(TestOrganizations.TEST_ORGANIZATION,
                List.of(OutboxEventStatus.CANCELLED), NOW, PageRequest.of(0, 10))).containsExactly(disposable);
        assertThat(outbox.deleteTerminalEventsByIds(List.of(disposable),
                List.of(OutboxEventStatus.CANCELLED))).isOne();
    }

    @Test
    void atomicDuplicateInsertsCommitWithoutMaskingOtherConstraints() {
        UUID attemptId = closedAttempt("CHALLENGE_COMPLETED", NOW.minusDays(20));
        UUID closure = closureOf(attemptId);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            OutboxEventEntity duplicate = outbox.findById(closure).orElseThrow();
            // A distinct event identity still collides with the single active closure guard.
            OutboxEventEntity candidate = OutboxEventEntity.builder().id(UUID.randomUUID())
                    .organizationId(duplicate.getOrganizationId()).aggregateType("Attempt").aggregateId(attemptId)
                    .eventType(duplicate.getEventType()).payload(duplicate.getPayload())
                    .status(OutboxEventStatus.PENDING).createdBy(STUDENT_ID).createdAt(NOW).build();
            assertThat(outbox.insertClosureIfAbsent(candidate)).isZero();
            UUID answer = UUID.randomUUID();
            AttemptLiquidationConfirmationEntity confirmation = new AttemptLiquidationConfirmationEntity(
                    answer, closure, attemptId, Instant.now());
            assertThat(confirmations.insertIfAbsent(confirmation)).isOne();
            assertThat(confirmations.insertIfAbsent(confirmation)).isZero();
            AttemptLiquidationRejectionEntity rejection = new AttemptLiquidationRejectionEntity(
                    UUID.randomUUID(), closure, attemptId, "ACCOUNT_INACTIVE", null, Instant.now());
            assertThat(rejections.insertIfAbsent(rejection)).isOne();
            assertThat(rejections.insertIfAbsent(rejection)).isZero();
        });
        assertThat(confirmations.findByAttemptIdOrderByReceivedAtDesc(attemptId)).hasSize(1);
        assertThat(rejections.findByAttemptIdOrderByReceivedAtDesc(attemptId)).hasSize(1);
        assertThatThrownBy(() ->
                new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                        confirmations.insertIfAbsent(new AttemptLiquidationConfirmationEntity(
                                UUID.randomUUID(), UUID.randomUUID(), attemptId, Instant.now()))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(confirmations.findByAttemptIdOrderByReceivedAtDesc(attemptId)).hasSize(1);
    }

    private UUID closedAttempt(String eventType, LocalDateTime createdAt) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(AUTHOR_ID)
                .createdAt(createdAt.minusDays(1))
                .build());
        UUID versionId = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Purge retention")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .createdBy(AUTHOR_ID)
                .createdAt(createdAt.minusDays(1))
                .build()).getId();
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .authorizationRef("authorization-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .coins(new BigDecimal("100.00"))
                .experience(250)
                .startedAt(createdAt.minusHours(2))
                .submittedAt(createdAt.minusHours(1))
                .completedAt(createdAt.minusHours(1))
                .createdBy(STUDENT_ID)
                .createdAt(createdAt.minusHours(2))
                .build());
        results.saveAndFlush(AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("86"))
                .idempotencyKey(attemptId.toString())
                .createdBy(STUDENT_ID)
                .evaluatedAt(createdAt.minusHours(1))
                .build());
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("Attempt")
                .aggregateId(attemptId)
                .messageKey(STUDENT_ID.toString())
                .eventType(eventType)
                .payload("{\"eventId\":\"" + attemptId + "\"}")
                .status(OutboxEventStatus.PUBLISHED)
                .createdBy(STUDENT_ID)
                .createdAt(createdAt)
                .attemptCount(1)
                .build());
        return attemptId;
    }

    private UUID closureOf(UUID attemptId) {
        return outbox.findByAggregateId(attemptId).stream()
                .map(OutboxEventEntity::getId)
                .findFirst()
                .orElseThrow();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }
}
