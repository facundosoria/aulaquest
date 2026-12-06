package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Validates real PostgreSQL row locking and the forward migration identity guard. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true", "eureka.client.enabled=false",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.outbox-recovery.enabled=false",
        "app.llm.evaluation-snapshot.enabled=true"})
class AttemptClosedRecoveryPostgresTest extends AttemptClosedRecoveryIntegrationTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptClosedRecoveryPostgresTest.class);

    @DynamicPropertySource
    static void configuresDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void migrationRejectsASecondAttemptClosedIdentityEvenWithANewEventId() {
        String id = createAttempt();
        freeze.freeze(id, "a".repeat(40));
        var original = events(id).getFirst();
        var duplicate = LlmOutboxEventEntity.builder().id(UUID.randomUUID()).aggregateId(id)
                .organizationId(original.getOrganizationId())
                .eventType("ATTEMPT_CLOSED").eventBody(original.getEventBody()).traceparent(original.getTraceparent())
                .requestId(original.getRequestId()).status(LlmOutboxStatus.PENDING).createdAt(original.getCreatedAt())
                .nextAttemptAt(original.getNextAttemptAt()).build();
        assertThatThrownBy(() -> outbox.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
    }
}
