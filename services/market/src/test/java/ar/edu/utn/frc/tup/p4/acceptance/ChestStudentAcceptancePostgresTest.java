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
 * US-12003 T04 on the production engine: every scenario of
 * {@link ChestStudentAcceptanceTest}, inherited as it is, against PostgreSQL 16
 * with the schema Flyway creates and Hibernate validates, as in production. So the
 * ordering by id, the scale of the stored values and the chest CHECKs of the V16
 * run on the real database. {@code disabledWithoutDocker = true}: skipped, not
 * failed, without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-12003 T04: vista de cofres del alumno de punta a punta, en PostgreSQL")
class ChestStudentAcceptancePostgresTest extends ChestStudentAcceptanceTest {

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
    @DisplayName("Los escenarios corren en PostgreSQL 16 sobre las tablas de cofres que crea Flyway")
    void runsOnPostgresWithTheChestTables() {
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16");
        assertThat(jdbc.queryForList("select table_name from information_schema.tables "
                + "where table_schema = 'public' and table_name in ('chests', 'chest_rewards')", String.class))
                .containsExactlyInAnyOrder("chests", "chest_rewards");
    }
}
