package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V203: el perfil se guarda con su organizacion, se reemplaza y la organizacion es obligatoria. */
@Testcontainers(disabledWithoutDocker = true)
class AiUsageProfileRepositoryPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AiUsageProfileRepositoryPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static AiUsageProfileRepository repository;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        repository = new AiUsageProfileRepository(jdbc);
    }

    @Test
    void organizationIsNotNullAndHasNoDefault() {
        String nullable = jdbc.queryForObject("""
                SELECT is_nullable || '/' || COALESCE(column_default, 'none') FROM information_schema.columns
                 WHERE table_name = 'attempt_ai_usage_profile' AND column_name = 'organization_id'
                """, String.class);

        assertThat(nullable).isEqualTo("NO/none");
    }

    @Test
    void aProfileOfAnUnknownAttemptIsRefused() {
        assertThatThrownBy(() -> repository.upsert(UUID.randomUUID().toString(), UUID.randomUUID(), "aiu-v1",
                "{}", Instant.now())).isInstanceOf(RuntimeException.class);
        assertThat(repository.find("missing")).isEmpty();
    }
}
