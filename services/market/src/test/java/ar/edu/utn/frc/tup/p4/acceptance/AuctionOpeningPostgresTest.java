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
 * US-8394 T03, CA3 and CA4 on the production engine: every scenario of
 * {@link AuctionOpeningAcceptanceTest}, the concurrent sweeps included,
 * against PostgreSQL 16 with the schema Flyway creates and Hibernate
 * validates, so the optimistic lock on {@code auctions.version} is the real
 * one. {@code disabledWithoutDocker = true}: skipped, not failed, without a
 * Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-8394 T03: scheduled auctions open exactly once on PostgreSQL")
class AuctionOpeningPostgresTest extends AuctionOpeningAcceptanceTest {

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
    @DisplayName("The sweeps run on PostgreSQL 16 over the Flyway schema")
    void sweepsRunOnTheFlywaySchema() {
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'version'
                """, Integer.class)).isEqualTo(1);
    }
}
