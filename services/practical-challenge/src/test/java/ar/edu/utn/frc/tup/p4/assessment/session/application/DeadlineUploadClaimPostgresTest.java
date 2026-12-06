package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the claim workflow and constraints against the Flyway schema on PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-upload.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
@Import(DeadlineUploadClaimIntegrationTest.FixedClockConfig.class)
class DeadlineUploadClaimPostgresTest extends DeadlineUploadClaimIntegrationTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(DeadlineUploadClaimPostgresTest.class);

    @Autowired
    private JdbcTemplate postgres;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void theDatabaseRejectsAnInvalidCommitEvenIfItBypassesTheService() {
        String attemptId = reserveAndConfirm(null);

        assertThatThrownBy(() -> postgres.update(
                "UPDATE deadline_upload_claims SET commit_sha = 'HEAD' WHERE attempt_id = ?", attemptId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("ck_deadline_upload_claims_sha");
    }
}
