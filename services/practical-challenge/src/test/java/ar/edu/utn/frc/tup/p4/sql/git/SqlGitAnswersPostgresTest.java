package ar.edu.utn.frc.tup.p4.sql.git;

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
 * The answer source and the answer snapshot migrations on a real PostgreSQL, not only on H2: they run after every
 * earlier migration, databases start empty so they backfill nothing, and their constraints refuse what the model forbids.
 */
@SpringJUnitConfig(SqlGitAnswersPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class SqlGitAnswersPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                .withMemory(8L * 1024 * 1024 * 1024)
                .withMemorySwap(10L * 1024 * 1024 * 1024)
                .withNanoCPUs(2_000_000_000L));

    private static final String SHA = "a".repeat(40);

    private static final UUID ORGANIZATION = UUID.randomUUID();

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aGitAttemptMayPinAGradingVersionAndAnInlineOneMust() {
        String challenge = challenge(jdbc);
        UUID version = UUID.randomUUID();
        jdbc.update("INSERT INTO inline_grading_versions (inline_grading_version_id, practical_challenge_id,"
                + " template_commit_sha, source, answer_key, created_at) VALUES (?, ?, ?, '', '{}', now())",
                version, challenge, SHA);

        jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id, creation_datetime, answer_source,"
                + " inline_grading_version_id) VALUES ('" + ORGANIZATION + "', 'sql-git', ?, now(), 'GIT', ?)", challenge, version);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id,"
                + " creation_datetime, answer_source) VALUES ('" + ORGANIZATION + "', 'inline-no-version', ?, now(), 'INLINE')", challenge))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id,"
                + " creation_datetime, answer_source) VALUES ('" + ORGANIZATION + "', 'bad', ?, now(), 'SOMEWHERE')", challenge))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anAttemptWithoutItsOrganizationIsRefusedWhateverItsAnswerSource() {
        String challenge = challenge(jdbc);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url,"
                + " creation_datetime, answer_source) VALUES ('no-org', ?, 'https://example.invalid/r', now(), 'GIT')",
                challenge)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aRowThatDoesNotSayItsSourceDefaultsToGit() {
        String challenge = challenge(jdbc);

        jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id, repository_url, creation_datetime)"
                + " VALUES ('" + ORGANIZATION + "', 'default-source', ?, 'https://example.invalid/r', now())", challenge);

        assertThat(jdbc.queryForObject("SELECT answer_source FROM attempts WHERE attempt_id = 'default-source'",
                String.class)).isEqualTo("GIT");
    }

    @Test
    void theSnapshotHasOneRowPerAttemptAndOnlyAReadableFileHasAScript() {
        String challenge = challenge(jdbc);
        jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id, repository_url, creation_datetime)"
                + " VALUES ('" + ORGANIZATION + "', 'snap-1', ?, 'https://example.invalid/r', now())", challenge);

        jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path, commit_sha, blob_sha, outcome,"
                + " script, created_at) VALUES ('snap-1', 'solution.sql', ?, ?, 'PRESENT', 'select 1', now())",
                SHA, SHA);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path,"
                + " outcome, script, created_at) VALUES ('snap-1', 'solution.sql', 'MISSING', '', now())"))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO attempts (organization_id, attempt_id, practical_challenge_id, repository_url, creation_datetime)"
                + " VALUES ('" + ORGANIZATION + "', 'snap-2', ?, 'https://example.invalid/r', now())", challenge);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path,"
                + " outcome, script, created_at) VALUES ('snap-2', 'solution.sql', 'MISSING', 'select 1', now())"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path,"
                + " outcome, script, created_at) VALUES ('snap-2', 'solution.sql', 'UNKNOWN', '', now())"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path,"
                + " outcome, script, created_at) VALUES ('no-attempt', 'solution.sql', 'MISSING', '', now())"))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO attempt_sql_answer_snapshots (attempt_id, answer_path, outcome, script, created_at)"
                + " VALUES ('snap-2', 'solution.sql', 'TOO_LARGE', '', now())");
    }

    private static String challenge(JdbcTemplate db) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        db.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        db.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        db.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        db.update("INSERT INTO practical_challenges (organization_id,practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version) "
                + "VALUES ('" + ORGANIZATION + "', ?, ?, 'test', 'https://example.invalid', 'sha', now(), 1)", challenge, type);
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
