package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the same result transitions against PostgreSQL and all forward Flyway migrations. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true", "eureka.client.enabled=false",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.outbox-recovery.enabled=false"})
class LlmResultStatePostgresTest extends LlmResultStateIntegrationTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(LlmResultStatePostgresTest.class);
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configuresDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void migrationDefaultPreservesLegacyRowsAndTerminalPrecedence() {
        var attempt = attempt();
        insertLegacy(attempt.getId(), "DONE", 87, "2026-10-09T12:00:00Z");
        insertLegacy(attempt.getId(), "PENDING", null, "2026-10-09T13:00:00Z");

        assertThat(audit(attempt)).allSatisfy(row ->
                assertThat(row.getDisposition()).isEqualTo(LlmResultDisposition.APPLIED));
        assertThat(effective.find(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
            assertThat(result.getScore()).isEqualTo(87.0);
        });
    }

    private void insertLegacy(String attemptId, String status, Integer score, String timestamp) {
        jdbc.update("""
                INSERT INTO llm_corrections
                    (llm_correction_id, attempt_id, llm_call_id, score, status, creation_datetime, response_datetime)
                VALUES (?, ?, ?, ?, ?, CAST(? AS timestamptz), CAST(? AS timestamptz))
                """, UUID.randomUUID(), attemptId, UUID.randomUUID().toString(), score, status, timestamp, timestamp);
    }
}
