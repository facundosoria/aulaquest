package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs durable ordering and rollback against the production migrations and PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.jpa.show-sql=false", "eureka.client.enabled=false", "app.assessment.deadline-freeze.enabled=false"})
class MotorDeliveryPostgresTest extends MotorDeliveryIntegrationTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(MotorDeliveryPostgresTest.class);

    @Autowired
    private MotorDeliveryStore store;

    @Autowired
    private MotorDeliveryRepository repository;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void aDisabledCorrectionIsEligibleWithoutAnAnnouncementOnPostgres() {
        String attemptId = new AttemptFixture(context).createAttempt("postgres-student").getId();
        jdbc.update("UPDATE attempts SET llm_allowed = false WHERE attempt_id = ?", attemptId);

        store.correction(new ChallengeCorrectedPayload(attemptId, BigDecimal.TEN, "COMPLETED"));

        assertThat(repository.findByAttemptIdAndIdentityKey(attemptId, "ANNOUNCEMENT")).isEmpty();
        Instant cutoff = repository.findByAttemptIdAndIdentityKey(attemptId, "CORRECTION")
                .orElseThrow().getNextAttemptAt();
        assertThat(repository.findReady(cutoff, PageRequest.of(0, 50)))
                .extracting(MotorDeliveryEntity::getKind).containsExactly("CORRECTION");
    }
}
