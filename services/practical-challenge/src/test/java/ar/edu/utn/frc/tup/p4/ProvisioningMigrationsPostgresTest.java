package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Applies the real migrations on a fresh PostgreSQL in two steps: first up to the last schema
 * that does not know about the provisioning state, with legacy rows already stored, then to
 * the latest. It proves that the provisioning migrations backfill every legacy row as READY and
 * that their CHECK constraints hold. Skipped when Docker is not available, like the other
 * PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SuppressWarnings("PMD.CommentSize")
class ProvisioningMigrationsPostgresTest {

    /** Last migration before the provisioning ones. */
    private static final String BEFORE_PROVISIONING = "50";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(ProvisioningMigrationsPostgresTest.class);

    private static JdbcTemplate jdbc;

    private static String legacyChallenge;

    private static String legacyAttempt;

    private static String legacyInlineAttempt;

    @BeforeAll
    static void migrateInTwoSteps() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .target(BEFORE_PROVISIONING).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        String type = catalogType();
        legacyChallenge = challenge(type);
        legacyAttempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime) "
                + "VALUES (?, ?, 'https://example.invalid/legacy', now())", legacyAttempt, legacyChallenge);
        legacyInlineAttempt = UUID.randomUUID().toString();
        String gradingVersion = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO inline_grading_versions (inline_grading_version_id, practical_challenge_id, "
                + "template_commit_sha, source, answer_key, created_at) "
                + "VALUES (CAST(? AS uuid), ?, 'inline-sha', 'source', 'key', now())", gradingVersion, legacyChallenge);
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                + "inline_grading_version_id) VALUES (?, ?, NULL, now(), CAST(? AS uuid))",
                legacyInlineAttempt, legacyChallenge, gradingVersion);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("108").load().migrate();
    }

    @Test
    void backfillsEveryLegacyRowAsReadyWithAFreshAttemptBudget() {
        assertThat(jdbc.queryForObject(
                "SELECT provisioning_status FROM practical_challenges WHERE practical_challenge_id = ?",
                String.class, legacyChallenge)).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT provisioning_attempts FROM practical_challenges "
                + "WHERE practical_challenge_id = ?", Integer.class, legacyChallenge)).isZero();
        assertThat(jdbc.queryForObject("SELECT provisioning_status FROM attempts WHERE attempt_id = ?",
                String.class, legacyAttempt)).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT provisioning_status FROM attempts WHERE attempt_id = ?",
                String.class, legacyInlineAttempt)).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT provisioning_claim_token FROM attempts WHERE attempt_id = ?",
                String.class, legacyAttempt)).isNull();
        assertThat(jdbc.queryForObject("SELECT provisioning_claim_token FROM practical_challenges "
                + "WHERE practical_challenge_id = ?", String.class, legacyChallenge)).isNull();
    }

    @Test
    void theChallengeAcceptsAProvisioningRowWithoutAVersionCommit() {
        String id = challenge(catalogType(), "PROVISIONING", null);

        assertThat(jdbc.queryForObject("SELECT version_commit_sha FROM practical_challenges "
                + "WHERE practical_challenge_id = ?", String.class, id)).isNull();
    }

    @Test
    void theChallengeRefusesAReadyRowWithoutAVersionCommitAndAnUnknownStatus() {
        String type = catalogType();

        assertThatThrownBy(() -> challenge(type, "READY", null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> challenge(type, "BOGUS", "sha")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theAttemptRefusesAnUnknownStatusAndAReadyWorkspaceWithoutRepository() {
        assertThatThrownBy(() -> attempt("BOGUS", "https://example.invalid/r"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> attempt("READY", null)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theAttemptAcceptsAProvisioningRowWithoutRepositoryAndTheClaimTokenColumnsHoldAUuid() {
        String id = attempt("PROVISIONING", null);
        String token = UUID.randomUUID().toString();

        jdbc.update("UPDATE attempts SET provisioning_claim_token = ? WHERE attempt_id = ?", token, id);

        assertThat(jdbc.queryForObject("SELECT provisioning_claim_token FROM attempts WHERE attempt_id = ?",
                String.class, id)).isEqualTo(token);
        String challenge = challenge(catalogType(), "PROVISIONING", null);
        jdbc.update("UPDATE practical_challenges SET provisioning_claim_token = ? WHERE practical_challenge_id = ?",
                token, challenge);
        assertThat(jdbc.queryForObject("SELECT provisioning_claim_token FROM practical_challenges "
                + "WHERE practical_challenge_id = ?", String.class, challenge)).isEqualTo(token);
    }

    @Test
    void theSweeperIndexesExist() {
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE indexname IN "
                + "('ix_challenge_provisioning_due', 'ix_attempt_provisioning_due')", String.class)).hasSize(2);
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

    private static String challenge(String type, String status, String versionCommitSha) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version,provisioning_status) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', ?, now(), 1, ?)", id, type, versionCommitSha,
                status);
        return id;
    }

    private static String attempt(String status, String repositoryUrl) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                + "provisioning_status) VALUES (?, ?, ?, now(), ?)", id, legacyChallenge, repositoryUrl, status);
        return id;
    }
}
