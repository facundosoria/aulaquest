package ar.edu.utn.frc.tup.p4.acceptance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-9473 T06, CA3 on the production engine: the races of
 * {@link GoalContributionConcurrencyAcceptanceTest}, inherited as they are,
 * against PostgreSQL 16 with the schema Flyway creates (V1 to V14) and
 * Hibernate validates, as in production. So the goal lock, the unique
 * constraints the idempotency race relies on and the CHECKs are the real
 * ones. Everything else keeps the test profile: mock transport, Cursos stub
 * and no Kafka. {@code disabledWithoutDocker = true}: skipped, not failed,
 * without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-9473 T06: aportes concurrentes a una meta, de punta a punta, en PostgreSQL")
class GoalContributionConcurrencyPostgresTest extends GoalContributionConcurrencyAcceptanceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    @DisplayName("Las carreras corren en PostgreSQL sobre el esquema de Flyway, con los unique que usa el servicio")
    void racesRunOnTheFlywaySchema() {
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16");
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14",
                        "15", "16", "17", "18", "19", "21", "22", "23", "26", "27", "28", "29", "30",
                        "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47",
                        "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61");
        assertThat(jdbc.queryForList("select conname from pg_constraint where conname in "
                + "('uk_goal_contribution_request_student_idempotency_key', 'uk_goal_contribution_goal_student')",
                String.class))
                .containsExactlyInAnyOrder("uk_goal_contribution_request_student_idempotency_key",
                        "uk_goal_contribution_goal_student");
    }
}
