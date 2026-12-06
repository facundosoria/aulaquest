package ar.edu.utn.frc.tup.p4.assessment.session.application;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies every Flyway migration, including the new activation/abort/cleanup one,
 * against real PostgreSQL and checks the schema the lifecycle relies on.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
class AttemptActivationPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptActivationPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private EntityManager entityManager;

    @Test
    void theActivationAndCleanupColumnsAndConstraintExist() {
        List<String> columns = jdbc.queryForList("select column_name from information_schema.columns "
                + "where table_name = 'attempts'", String.class);
        assertThat(columns).contains("activation_required", "activated_at", "activation_key",
                "activation_started_at", "activation_deadline", "desktop_session_id", "absolute_deadline",
                "technical_aborted_at", "technical_abort_reason", "technical_abort_key",
                "repository_provider_id", "cleanup_state", "cleanup_reason", "cleanup_not_before",
                "cleanup_attempts", "cleanup_claimed_until", "cleanup_claim_token");

        List<String> sessionColumns = jdbc.queryForList("select column_name from information_schema.columns "
                + "where table_name = 'assessment_sessions'", String.class);
        assertThat(sessionColumns).contains("desktop_ready_at");

        String check = jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint "
                + "where conname = 'ck_attempt_cleanup_state'", String.class);
        assertThat(check).contains("NOT_REQUIRED", "PENDING", "CONFIRMED", "PRESERVED");

        Integer providerIdLength = jdbc.queryForObject("select character_maximum_length "
                + "from information_schema.columns where table_name = 'attempts' "
                + "and column_name = 'repository_provider_id'", Integer.class);
        assertThat(providerIdLength).isGreaterThanOrEqualTo(140);
    }

    @Test
    void theGeneratedCheckpointPersistsAProviderFullNameLongerThan64Characters() {
        AttemptEntity attempt = provisioningAttempt();
        String providerId = providerFullName();
        String head = "a".repeat(40);

        assertThat(attempts.recordGeneratedRepository(attempt.getId(), providerId, head, Instant.now()))
                .isEqualTo(1);
        entityManager.clear();

        AttemptEntity stored = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(stored.getRepositoryProviderId()).isEqualTo(providerId);
        assertThat(stored.getRepositoryGeneratedHead()).isEqualTo(head);
    }

    @Test
    void theReadyTransitionPersistsAProviderFullNameLongerThan64Characters() {
        AttemptEntity attempt = provisioningAttempt();
        String providerId = providerFullName();
        String head = "b".repeat(40);

        attempt.completeProvisioning("https://github.com/" + providerId, head, providerId, Instant.now());
        attempts.saveAndFlush(attempt);
        entityManager.clear();

        AttemptEntity stored = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(stored.getProvisioningStatus()).isEqualTo(ProvisioningStatus.READY);
        assertThat(stored.getRepositoryProviderId()).isEqualTo(providerId);
        assertThat(stored.getHeadSha()).isEqualTo(head);
    }

    private static String providerFullName() {
        return "o".repeat(39) + "/" + "r".repeat(100);
    }

    private AttemptEntity provisioningAttempt() {
        AttemptEntity seeded = new AttemptFixture(context).createAttempt("student-identity-" + UUID.randomUUID());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return attempts.saveAndFlush(AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(seeded.getOrganizationId())
                .practicalChallenge(seeded.getPracticalChallenge())
                .studentId(seeded.getStudentId())
                .courseCohortId(seeded.getCourseCohortId())
                .repositoryUrl("https://github.com/org/attempt-" + suffix)
                .repositoryName("identity-" + suffix + "-1")
                .attemptOrdinal(1)
                .creationDatetime(Instant.now().minusSeconds(120))
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .activationRequired(true)
                .build());
    }
}
