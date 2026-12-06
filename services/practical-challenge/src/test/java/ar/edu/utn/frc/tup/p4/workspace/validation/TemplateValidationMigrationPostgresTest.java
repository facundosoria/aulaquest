package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;
import javax.sql.DataSource;

/**
 * The validation-report migration on a real PostgreSQL that starts empty: it builds with the whole history, owns no
 * organization column because the table is a child of its challenge, and its constraints refuse what the model
 * forbids.
 */
@SpringJUnitConfig(TemplateValidationMigrationPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class TemplateValidationMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                .withMemory(8L * 1024 * 1024 * 1024)
                .withMemorySwap(10L * 1024 * 1024 * 1024)
                .withNanoCPUs(2_000_000_000L));

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final UUID ORGANIZATION = UUID.randomUUID();

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theTableIsAChildOfItsChallengeAndOwnsNoOrganization() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'challenge_template_validations' AND column_name = "
                + "'organization_id'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.table_constraints WHERE "
                + "table_schema = current_schema() AND table_name = 'challenge_template_validations' AND "
                + "constraint_type = 'FOREIGN KEY'", Integer.class)).isEqualTo(1);
    }

    @Test
    void oneReportPerChallengeCommitsAndRuleSetVersion() {
        String challenge = challenge();
        insert(challenge, MAIN, TESTS, "1", "VALID");

        assertThatThrownBy(() -> insert(challenge, MAIN, TESTS, "1", "INVALID"))
                .isInstanceOf(DataIntegrityViolationException.class);
        insert(challenge, MAIN, TESTS, "2", "INVALID");
        insert(challenge, MAIN, "", "1", "VALID");
        assertThatThrownBy(() -> insert(challenge, MAIN, "", "1", "VALID"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aReportNeedsItsChallengeAKnownStatusAndAnExplicitTestsSha() {
        assertThatThrownBy(() -> insert(UUID.randomUUID().toString(), MAIN, TESTS, "1", "VALID"))
                .isInstanceOf(DataIntegrityViolationException.class);
        String challenge = challenge();
        assertThatThrownBy(() -> insert(challenge, MAIN, TESTS, "1", "BOGUS"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO challenge_template_validations (id, challenge_id, "
                + "main_sha, tests_sha, validator_version, status, report, created_at) VALUES (?, ?, ?, NULL, '1', "
                + "'VALID', '{}', now())", UUID.randomUUID(), challenge, MAIN))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insert(String challenge, String main, String tests, String version, String status) {
        jdbc.update("INSERT INTO challenge_template_validations (id, challenge_id, main_sha, tests_sha, "
                + "validator_version, status, report, created_at) VALUES (?, ?, ?, ?, ?, ?, '{}', now())",
                UUID.randomUUID(), challenge, main, tests, version, status);
    }

    private String challenge() {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, "
                + "true)", profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (organization_id,practical_challenge_id,challenge_type_id,"
                + "statement,repository_url,version_commit_sha,creation_datetime,version) VALUES ('" + ORGANIZATION
                + "', ?, ?, 'test', 'https://example.invalid', 'sha', now(), 1)", challenge, type);
        return challenge;
    }

    @Configuration
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }
    }
}
