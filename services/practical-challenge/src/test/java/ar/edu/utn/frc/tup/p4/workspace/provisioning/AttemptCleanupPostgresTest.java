package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the cleanup checkpoints against real PostgreSQL and the production
 * repositories: the generated head is durable and immutable, a cleanup lease and
 * its backoff survive a restart, and a late provider result after a technical
 * abort is recorded without resurrecting the attempt.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never", "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"})
class AttemptCleanupPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptCleanupPostgresTest.class);

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private AttemptTechnicalAbortService aborts;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private EntityManager entityManager;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void generatedHeadCheckpointIsDurableAndNeverReplaced() {
        AttemptEntity attempt = provisioningAttempt();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String firstHead = "a".repeat(40);

        assertThat(attempts.recordGeneratedRepository(attempt.getId(), "provider-1", firstHead, now)).isEqualTo(1);
        entityManager.clear();
        AttemptEntity stored = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(stored.getRepositoryGeneratedHead()).isEqualTo(firstHead);
        assertThat(stored.getRepositoryProviderId()).isEqualTo("provider-1");
        assertThat(stored.getRepositoryGeneratedAt()).isEqualTo(now);

        assertThat(attempts.recordGeneratedRepository(attempt.getId(), "provider-2", "b".repeat(40),
                now.plusSeconds(5))).isZero();
        entityManager.clear();
        AttemptEntity unchanged = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(unchanged.getRepositoryGeneratedHead()).isEqualTo(firstHead);
        assertThat(unchanged.getRepositoryProviderId()).isEqualTo("provider-1");
    }

    @Test
    void cleanupLeaseAndBackoffSurviveARestart() {
        AttemptEntity attempt = provisioningAttempt();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        attempt.enqueueCleanup(now, null);
        attempts.saveAndFlush(attempt);

        assertThat(attempts.claimCleanup(attempt.getId(), AttemptEntity.CLEANUP_PENDING, now,
                now.plusSeconds(120), "run-a")).isEqualTo(1);
        assertThat(attempts.claimCleanup(attempt.getId(), AttemptEntity.CLEANUP_PENDING, now,
                now.plusSeconds(120), "run-b")).isZero();
        assertThat(attempts.rescheduleCleanup(attempt.getId(), "run-b", AttemptEntity.CLEANUP_PENDING,
                now.plusSeconds(30), "CLEANUP_RETRY_PENDING")).isZero();
        assertThat(attempts.rescheduleCleanup(attempt.getId(), "run-a", AttemptEntity.CLEANUP_PENDING,
                now.plusSeconds(30), "CLEANUP_RETRY_PENDING")).isEqualTo(1);

        entityManager.clear();
        AttemptEntity rescheduled = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(rescheduled.getCleanupState()).isEqualTo(AttemptEntity.CLEANUP_PENDING);
        assertThat(rescheduled.getCleanupReason()).isEqualTo("CLEANUP_RETRY_PENDING");
        assertThat(rescheduled.getCleanupNotBefore()).isEqualTo(now.plusSeconds(30));
        assertThat(rescheduled.getCleanupAttempts()).isEqualTo(1);
        assertThat(rescheduled.getCleanupClaimToken()).isNull();

        assertThat(attempts.claimCleanup(attempt.getId(), AttemptEntity.CLEANUP_PENDING, now.plusSeconds(29),
                now.plusSeconds(120), "run-c")).isZero();
        assertThat(attempts.claimCleanup(attempt.getId(), AttemptEntity.CLEANUP_PENDING, now.plusSeconds(30),
                now.plusSeconds(150), "run-c")).isEqualTo(1);
        assertThat(attempts.confirmCleanup(attempt.getId(), "run-a", AttemptEntity.CLEANUP_CONFIRMED)).isZero();
        assertThat(attempts.confirmCleanup(attempt.getId(), "run-c", AttemptEntity.CLEANUP_CONFIRMED)).isEqualTo(1);

        entityManager.clear();
        AttemptEntity confirmed = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(confirmed.getCleanupState()).isEqualTo(AttemptEntity.CLEANUP_CONFIRMED);
        assertThat(confirmed.getCleanupReason()).isNull();
        assertThat(confirmed.getCleanupClaimToken()).isNull();
    }

    @Test
    void lateProviderResultAfterATechnicalAbortIsCheckpointedWithoutResurrectingTheAttempt() {
        AttemptEntity attempt = provisioningAttempt();
        assertThat(aborts.abortExpired(attempt.getId(), AttemptTechnicalAbortService.PREPARATION_TIMEOUT,
                "preparation-limit-expired")).isPresent();

        entityManager.clear();
        AttemptEntity aborted = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(aborted.getProvisioningStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(aborted.getTechnicalAbortReason()).isEqualTo(AttemptTechnicalAbortService.PREPARATION_TIMEOUT);
        assertThat(aborted.getCleanupState()).isEqualTo(AttemptEntity.CLEANUP_PENDING);

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String lateHead = "c".repeat(40);
        assertThat(attempts.recordGeneratedRepository(attempt.getId(), "provider-late", lateHead, now)).isEqualTo(1);

        entityManager.clear();
        AttemptEntity fenced = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(fenced.getProvisioningStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(fenced.getRepositoryGeneratedHead()).isEqualTo(lateHead);
        assertThat(fenced.getCleanupState()).isEqualTo(AttemptEntity.CLEANUP_PENDING);
        assertThat(attempts.requeueFailed(attempt.getId(), ProvisioningStatus.FAILED,
                ProvisioningStatus.PROVISIONING, now)).isZero();
        assertThat(attempts.findDueForCleanup(AttemptEntity.CLEANUP_PENDING, now, PageRequest.of(0, 10)))
                .contains(attempt.getId());
        assertThat(attempts.claimCleanup(attempt.getId(), AttemptEntity.CLEANUP_PENDING, now,
                now.plusSeconds(120), "cleanup-run")).isEqualTo(1);
    }

    private AttemptEntity provisioningAttempt() {
        AttemptEntity seeded = new AttemptFixture(context).createAttempt("student-cleanup-" + UUID.randomUUID());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(seeded.getOrganizationId())
                .practicalChallenge(seeded.getPracticalChallenge())
                .studentId(seeded.getStudentId())
                .courseCohortId(seeded.getCourseCohortId())
                .repositoryUrl("https://github.com/org/attempt-" + suffix)
                .repositoryName("challenge-" + suffix + "-1")
                .attemptOrdinal(1)
                .creationDatetime(Instant.now().minusSeconds(120))
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .activationRequired(true)
                .build();
        return attempts.saveAndFlush(attempt);
    }
}
