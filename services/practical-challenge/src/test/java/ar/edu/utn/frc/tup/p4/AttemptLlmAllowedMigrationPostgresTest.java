package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the real migrations on a fresh PostgreSQL in two steps: first up to the last schema
 * without the per-attempt permission, with a legacy row already stored, then to the latest. It
 * proves that the migration backfills legacy rows as allowed and rejects the permission by
 * default for new rows. Skipped when Docker is not available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SuppressWarnings("PMD.CommentSize")
class AttemptLlmAllowedMigrationPostgresTest {

    /** Last migration before the per-attempt permission. */
    private static final String BEFORE_LLM_ALLOWED = "64";

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptLlmAllowedMigrationPostgresTest.class);

    private static JdbcTemplate jdbc;

    private static Flyway migration;

    private static String legacyChallenge;

    private static String legacyAttempt;

    @BeforeAll
    static void migrateInTwoSteps() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .target(BEFORE_LLM_ALLOWED).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        legacyChallenge = challenge(catalogType());
        legacyAttempt = attempt(legacyChallenge, null);
        migration = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .target("108").load();
        migration.migrate();
    }

    @Test
    void migratesToTheLatestVersion() {
        assertThat(migration.info().current().getVersion().getVersion()).isEqualTo("108");
        assertThat(migration.info().pending()).isEmpty();
    }

    @Test
    void backfillsLegacyRowsAsAllowed() {
        assertThat(jdbc.queryForObject("SELECT llm_allowed FROM attempts WHERE attempt_id = ?",
                Boolean.class, legacyAttempt)).isTrue();
    }

    @Test
    void aNewRowThatOmitsThePermissionIsDeniedByTheDatabaseDefault() {
        String id = attempt(legacyChallenge, null);

        assertThat(jdbc.queryForObject("SELECT llm_allowed FROM attempts WHERE attempt_id = ?",
                Boolean.class, id)).isFalse();
    }

    @Test
    void explicitTrueAndFalseAreHonored() {
        String allowed = attempt(legacyChallenge, Boolean.TRUE);
        String denied = attempt(legacyChallenge, Boolean.FALSE);

        assertThat(jdbc.queryForObject("SELECT llm_allowed FROM attempts WHERE attempt_id = ?",
                Boolean.class, allowed)).isTrue();
        assertThat(jdbc.queryForObject("SELECT llm_allowed FROM attempts WHERE attempt_id = ?",
                Boolean.class, denied)).isFalse();
    }

    @Test
    void theColumnIsNotNullWithAFalseDefault() {
        Map<String, Object> column = jdbc.queryForMap("SELECT is_nullable, column_default "
                + "FROM information_schema.columns WHERE table_schema = current_schema() "
                + "AND table_name = 'attempts' AND column_name = 'llm_allowed'");

        assertThat(column.get("is_nullable")).isEqualTo("NO");
        assertThat(String.valueOf(column.get("column_default"))).isEqualTo("false");
    }

    private static String catalogType() {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        return type;
    }

    private static String challenge(String type) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1)", id, type);
        return id;
    }

    private static String attempt(String challenge, Boolean llmAllowed) {
        String id = UUID.randomUUID().toString();
        if (llmAllowed == null) {
            if (organizationColumnExists()) {
                jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, "
                        + "creation_datetime, organization_id) VALUES (?, ?, 'https://example.invalid/attempt', now(), ?)",
                        id, challenge, TEST_ORGANIZATION_ID);
            } else {
                jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, "
                        + "creation_datetime) VALUES (?, ?, 'https://example.invalid/attempt', now())", id, challenge);
            }
        } else if (organizationColumnExists()) {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                    + "llm_allowed, organization_id) VALUES (?, ?, 'https://example.invalid/attempt', now(), ?, ?)",
                    id, challenge, llmAllowed, TEST_ORGANIZATION_ID);
        } else {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                    + "llm_allowed) VALUES (?, ?, 'https://example.invalid/attempt', now(), ?)",
                    id, challenge, llmAllowed);
        }
        return id;
    }

    private static boolean organizationColumnExists() {
        return jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'attempts' AND column_name = 'organization_id'",
                Integer.class) > 0;
    }
}
