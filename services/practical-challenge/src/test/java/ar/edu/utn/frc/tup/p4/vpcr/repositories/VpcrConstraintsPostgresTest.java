package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Enforces the VPCR V157-V163 and V209 constraints on a disposable Flyway-migrated PostgreSQL database. */
@Testcontainers(disabledWithoutDocker = true)
class VpcrConstraintsPostgresTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("vpcr_constraints").withUsername("vpcr").withPassword("vpcr")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                .withMemory(8L * 1024 * 1024 * 1024)
                .withMemorySwap(10L * 1024 * 1024 * 1024)
                .withNanoCPUs(2_000_000_000L));

    private JdbcTemplate database(String schema) {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "&currentSchema=" + schema, POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA " + schema);
        Flyway.configure().dataSource(jdbc.getDataSource()).schemas(schema)
                .locations("classpath:db/migration").load().migrate();
        return jdbc;
    }

    @Test
    void commentTargetsEnforceTheV102FileAndPrMessageShapes() {
        JdbcTemplate jdbc = database("comment_targets");
        UUID content = content(jdbc, "comment-targets");
        UUID version = version(jdbc, content, "READY", 1);
        UUID submission = submission(jdbc, version);

        jdbc.update("INSERT INTO vpcr_submission_comment (id, review_submission_id, position, file_path,"
                + " start_line, end_line, side, severity, body, target_type)"
                + " VALUES (?, ?, 0, 'src/Main.java', 1, 2, 'NEW', 'MAJOR', 'Fix this', 'FILE')",
                UUID.randomUUID(), submission);
        jdbc.update("INSERT INTO vpcr_submission_comment (id, review_submission_id, position, pr_part,"
                + " severity, body, target_type) VALUES (?, ?, 1, 'DESCRIPTION', 'MINOR', 'Clarify',"
                + " 'PR_MESSAGE')", UUID.randomUUID(), submission);
        jdbc.update("INSERT INTO vpcr_submission_comment (id, review_submission_id, position, pr_part,"
                + " branch_role, severity, body, target_type) VALUES (?, ?, 2, 'BRANCH', 'HEAD',"
                + " 'SUGGESTION', 'Rename', 'PR_MESSAGE')", UUID.randomUUID(), submission);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM vpcr_submission_comment"
                + " WHERE review_submission_id = ?", Integer.class, submission)).isEqualTo(3);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, start_line, end_line, side, severity, body, target_type)"
                + " VALUES (?, ?, 3, 1, 1, 'NEW', 'MAJOR', 'orphan', 'FILE')", UUID.randomUUID(), submission))
                .as("a FILE comment without file_path breaks ck_vpcr_comment_target")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, file_path, start_line, end_line, side, pr_part,"
                + " severity, body, target_type) VALUES (?, ?, 3, 'src/Main.java', 1, 1, 'NEW',"
                + " 'DESCRIPTION', 'MAJOR', 'mixed', 'FILE')", UUID.randomUUID(), submission))
                .as("a FILE comment carrying pr_part breaks ck_vpcr_comment_target")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, file_path, pr_part, severity, body, target_type)"
                + " VALUES (?, ?, 3, 'src/Main.java', 'DESCRIPTION', 'MINOR', 'mixed', 'PR_MESSAGE')",
                UUID.randomUUID(), submission))
                .as("a PR_MESSAGE comment carrying file_path breaks ck_vpcr_comment_target")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, pr_part, severity, body, target_type)"
                + " VALUES (?, ?, 3, 'BRANCH', 'MINOR', 'roleless', 'PR_MESSAGE')",
                UUID.randomUUID(), submission))
                .as("BRANCH without branch_role breaks ck_vpcr_comment_target")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, pr_part, branch_role, severity, body, target_type)"
                + " VALUES (?, ?, 3, 'TITLE', 'HEAD', 'MINOR', 'role on non-branch', 'PR_MESSAGE')",
                UUID.randomUUID(), submission))
                .as("branch_role on a non-BRANCH pr_part breaks ck_vpcr_comment_target")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, file_path, start_line, end_line, side, severity,"
                + " body, target_type) VALUES (?, ?, 3, 'src/Main.java', 5, 2, 'NEW', 'MAJOR',"
                + " 'inverted', 'FILE')", UUID.randomUUID(), submission))
                .as("end_line < start_line breaks ck_vpcr_comment_lines")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id,"
                + " review_submission_id, position, file_path, start_line, end_line, side, severity,"
                + " body, target_type) VALUES (?, ?, 0, 'src/Other.java', 1, 1, 'NEW', 'MAJOR',"
                + " 'duplicate position', 'FILE')", UUID.randomUUID(), submission))
                .as("a repeated position breaks uq_vpcr_comment_position")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void versionRowsEnforceLifecycleLanguageStateAndSingleDraftRules() {
        JdbcTemplate jdbc = database("version_rules");
        UUID content = content(jdbc, "version-rules");
        UUID firstDraft = version(jdbc, content, "DRAFT", 1);
        assertThat(firstDraft).isNotNull();
        UUID ready = version(jdbc, content, "READY", 2);
        assertThat(ready).isNotNull();

        jdbc.update("INSERT INTO vpcr_content_version (id, content_id, version_number, status, title,"
                + " statement, language, pr_number, pr_title, pr_description, pr_author,"
                + " pr_state, pr_head_branch, pr_base_branch) VALUES (?, ?, 3, 'READY', 'Draft', 'Draft',"
                + " 'JAVA', 3, 'PR', 'Desc', 'Author', 'DRAFT', 'head', 'main')",
                UUID.randomUUID(), content);
        jdbc.update("INSERT INTO vpcr_content_version (id, content_id, version_number, status, title,"
                + " statement, language, pr_number, pr_title, pr_description, pr_author,"
                + " pr_state, pr_head_branch, pr_base_branch) VALUES (?, ?, 4, 'READY', 'Ready', 'Ready',"
                + " 'JAVA', 4, 'PR', 'Desc', 'Author', 'MERGED', 'head', 'main')",
                UUID.randomUUID(), content);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_version (id, content_id,"
                + " version_number, status, title, statement, language, pr_number,"
                + " pr_title, pr_description, pr_author, pr_state, pr_head_branch, pr_base_branch)"
                + " VALUES (?, ?, 5, 'PENDING', 'T', 'S', 'JAVA', 5, 'PR', 'D', 'A', 'OPEN',"
                + " 'h', 'b')", UUID.randomUUID(), content))
                .as("ck_vpcr_version_status only admits DRAFT and READY")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_version (id, content_id,"
                + " version_number, status, title, statement, language, pr_number,"
                + " pr_title, pr_description, pr_author, pr_state, pr_head_branch, pr_base_branch)"
                + " VALUES (?, ?, 5, 'DRAFT', 'T', 'S', 'PYTHON', 5, 'PR', 'D', 'A', 'OPEN',"
                + " 'h', 'b')", UUID.randomUUID(), content))
                .as("ck_vpcr_version_language only admits the supported languages")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_version (id, content_id,"
                + " version_number, status, title, statement, language, pr_number,"
                + " pr_title, pr_description, pr_author, pr_state, pr_head_branch, pr_base_branch)"
                + " VALUES (?, ?, 5, 'DRAFT', 'T', 'S', 'JAVA', 5, 'PR', 'D', 'A', 'REVIEW',"
                + " 'h', 'b')", UUID.randomUUID(), content))
                .as("ck_vpcr_version_pr_state only admits the D11 states after V104")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_version (id, content_id,"
                + " version_number, status, title, statement, language, pr_number,"
                + " pr_title, pr_description, pr_author, pr_state, pr_head_branch, pr_base_branch)"
                + " VALUES (?, ?, 1, 'READY', 'T', 'S', 'JAVA', 5, 'PR', 'D', 'A', 'OPEN',"
                + " 'h', 'b')", UUID.randomUUID(), content))
                .as("uq_vpcr_version_number rejects a repeated version number")
                .isInstanceOf(DataAccessException.class);

        UUID other = content(jdbc, "version-rules-other");
        jdbc.update("INSERT INTO vpcr_content_version (id, content_id, version_number, status, title,"
                + " statement, language, pr_number, pr_title, pr_description, pr_author,"
                + " pr_state, pr_head_branch, pr_base_branch) VALUES (?, ?, 1, 'READY', 'R', 'R',"
                + " 'JAVA', 1, 'PR', 'D', 'A', 'OPEN', 'h', 'b')", UUID.randomUUID(), other);
        jdbc.update("INSERT INTO vpcr_content_version (id, content_id, version_number, status, title,"
                + " statement, language, pr_number, pr_title, pr_description, pr_author,"
                + " pr_state, pr_head_branch, pr_base_branch) VALUES (?, ?, 2, 'DRAFT', 'D', 'D',"
                + " 'JAVA', 2, 'PR', 'D', 'A', 'OPEN', 'h', 'b')", UUID.randomUUID(), other);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vpcr_content_version WHERE content_id = ?"
                + " AND status = 'DRAFT'", Integer.class, other))
                .as("a READY and a DRAFT version coexist").isEqualTo(1);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_version (id, content_id,"
                + " version_number, status, title, statement, language, pr_number,"
                + " pr_title, pr_description, pr_author, pr_state, pr_head_branch, pr_base_branch)"
                + " VALUES (?, ?, 6, 'DRAFT', 'T', 'S', 'JAVA', 6, 'PR', 'D', 'A', 'OPEN',"
                + " 'h', 'b')", UUID.randomUUID(), content))
                .as("uq_vpcr_one_draft rejects a second DRAFT even with a new version number")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void versionLanguageAcceptsEverySupportedLanguageAndNull() {
        JdbcTemplate jdbc = database("language_rules");
        for (String language : java.util.List.of("JAVA", "JAVASCRIPT", "TYPESCRIPT", "CSHARP", "SQL")) {
            UUID content = content(jdbc, "language-" + language.toLowerCase(java.util.Locale.ROOT));
            assertThat(version(jdbc, content, "DRAFT", 1, language))
                    .as("V209 accepts " + language).isNotNull();
        }
        UUID draft = content(jdbc, "language-null");
        assertThat(version(jdbc, draft, "DRAFT", 1, null)).isNotNull();

        UUID unsupported = content(jdbc, "language-python");
        assertThatThrownBy(() -> version(jdbc, unsupported, "DRAFT", 1, "PYTHON"))
                .as("ck_vpcr_version_language rejects unsupported languages")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void fileRowsEnforcePathUniquenessAndContentPresence() {
        JdbcTemplate jdbc = database("file_rules");
        UUID content = content(jdbc, "file-rules");
        UUID version = version(jdbc, content, "DRAFT", 1);

        jdbc.update("INSERT INTO vpcr_content_file (id, version_id, path, position, original_content,"
                + " modified_content) VALUES (?, ?, 'src/Main.java', 0, 'old', 'new')",
                UUID.randomUUID(), version);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_file (id, version_id, path,"
                + " position, original_content, modified_content) VALUES (?, ?, 'src/Main.java', 1,"
                + " 'old2', 'new2')", UUID.randomUUID(), version))
                .as("uq_vpcr_file_path rejects a repeated path inside one version")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_file (id, version_id, path,"
                + " position, original_content, modified_content) VALUES (?, ?, 'src/Empty.java', 2,"
                + " null, null)", UUID.randomUUID(), version))
                .as("ck_vpcr_file_has_content rejects a file without either side")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void submissionRowsEnforceAttemptUniquenessAndTheSubmittedStatus() {
        JdbcTemplate jdbc = database("submission_rules");
        UUID content = content(jdbc, "submission-rules");
        UUID version = version(jdbc, content, "READY", 1);
        UUID submission = submission(jdbc, version);
        String attemptId = jdbc.queryForObject(
                "SELECT attempt_id FROM vpcr_submission WHERE id = ?", String.class, submission);

        assertThat(submission).isNotNull();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission (id, attempt_id,"
                + " content_version_id, content_version_number, decision, status, content_hash,"
                + " submitted_at) VALUES (?, ?, ?, 1, 'APPROVE', 'SUBMITTED', ?, now())",
                UUID.randomUUID(), attemptId, version, "a".repeat(64)))
                .as("attempt_id is unique per submission")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission (id, attempt_id, decision,"
                + " status, content_hash, submitted_at) VALUES (?, 'attempt-failed', 'APPROVE',"
                + " 'FAILED', ?, now())", UUID.randomUUID(), "a".repeat(64)))
                .as("ck_vpcr_submission_status only admits SUBMITTED")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void expectedFindingsEnforceSeverityAnchorRangesAndSides() {
        JdbcTemplate jdbc = database("finding_rules");
        UUID content = content(jdbc, "finding-rules");
        UUID version = version(jdbc, content, "READY", 1);
        UUID finding = finding(jdbc, version);

        jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id, position, side,"
                + " start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 0, 'NEW', 1, 2, ?, ?, false)", UUID.randomUUID(), finding,
                "vpcr-diff-v1:sha256:" + "a".repeat(64), "vpcr-anchor-v1:sha256:" + "b".repeat(64));

        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding (id, version_id, title,"
                + " severity, file_path, explanation) VALUES (?, ?, 'Bad', 'CRITICAL', 'src/Main.java',"
                + " null)", UUID.randomUUID(), version))
                .as("ck_vpcr_expected_finding_severity rejects unknown severities")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding (id, version_id, title,"
                + " severity, file_path, explanation) VALUES (?, ?, 'Orphan', 'MAJOR', 'src/Main.java',"
                + " null)", UUID.randomUUID(), UUID.randomUUID()))
                .as("fk_vpcr_expected_finding_version rejects unknown versions")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id,"
                + " position, side, start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 1, 'LEFT', 1, 2, 'h', 'f', false)", UUID.randomUUID(), finding))
                .as("ck_vpcr_expected_anchor_side only admits OLD and NEW")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id,"
                + " position, side, start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 1, 'OLD', 5, 2, 'h', 'f', false)", UUID.randomUUID(), finding))
                .as("ck_vpcr_expected_anchor_lines rejects end_line < start_line")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id,"
                + " position, side, start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 1, 'NEW', 1, 2, 'h', 'f', false)", UUID.randomUUID(), finding))
                .as("uq_vpcr_expected_anchor_range rejects a repeated range on one side")
                .isInstanceOf(DataAccessException.class);
        jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id, position, side,"
                + " start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 1, 'OLD', 1, 2, 'h', 'f', false)", UUID.randomUUID(), finding);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vpcr_expected_finding_anchor"
                + " WHERE finding_id = ?", Integer.class, finding))
                .as("the same range on the other side is allowed").isEqualTo(2);
    }

    @Test
    void versionFileSubmissionCommentAndAnchorForeignKeysAreEnforced() {
        JdbcTemplate jdbc = database("foreign_key_rules");
        UUID contentId = content(jdbc, "foreign-key-rules");
        UUID versionId = version(jdbc, contentId, "READY", 1);
        UUID submissionId = submission(jdbc, versionId);
        UUID findingId = finding(jdbc, versionId);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content (id, challenge_id, title, description,"
                + " diff, status, version_number) VALUES (?, ?, 'Duplicate', 'Statement', '[]', 'DRAFT', 1)",
                UUID.randomUUID(), "foreign-key-rules"))
                .as("uq_vpcr_content_challenge rejects duplicate challenge content")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> version(jdbc, UUID.randomUUID(), "DRAFT", 1))
                .as("fk_vpcr_version_content rejects a missing content row")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_content_file (id, version_id, path, position,"
                + " original_content, modified_content) VALUES (?, ?, 'Missing.java', 0, 'old', 'new')",
                UUID.randomUUID(), UUID.randomUUID()))
                .as("fk_vpcr_file_version rejects a missing version row")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission (id, attempt_id, content_version_id,"
                + " content_version_number, content_snapshot, decision, status, content_hash, submitted_at)"
                + " VALUES (?, ?, ?, 1, '[]', 'APPROVE', 'SUBMITTED', ?, now())",
                UUID.randomUUID(), UUID.randomUUID().toString(), UUID.randomUUID(), "a".repeat(64)))
                .as("fk_vpcr_submission_content_version rejects a missing pinned version")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_submission_comment (id, review_submission_id,"
                + " position, file_path, start_line, end_line, side, severity, body, target_type)"
                + " VALUES (?, ?, 0, 'src/Main.java', 1, 1, 'NEW', 'MAJOR', 'Comment', 'FILE')",
                UUID.randomUUID(), UUID.randomUUID()))
                .as("fk_review_comment_submission rejects a missing submission row")
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vpcr_expected_finding_anchor (id, finding_id,"
                + " position, side, start_line, end_line, diff_hash, fingerprint, stale)"
                + " VALUES (?, ?, 0, 'NEW', 1, 1, 'hash', 'fingerprint', false)",
                UUID.randomUUID(), UUID.randomUUID()))
                .as("fk_vpcr_expected_anchor_finding rejects a missing finding row")
                .isInstanceOf(DataAccessException.class);

        assertThat(submissionId).isNotNull();
        assertThat(findingId).isNotNull();
    }

    @Test
    void aReadyVpcrAttemptWithAPinnedVersionNeedsNoRepository() {
        JdbcTemplate jdbc = database("attempt_provisioning");
        String challenge = challenge(jdbc);
        UUID content = content(jdbc, challenge);
        UUID version = version(jdbc, content, "READY", 1);

        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, vpcr_content_version_id,"
                + " creation_datetime, organization_id) VALUES (?, ?, ?, now(), ?)",
                UUID.randomUUID().toString(), challenge, version, ORGANIZATION_ID);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempts WHERE practical_challenge_id = ?",
                Integer.class, challenge)).isEqualTo(1);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id,"
                + " creation_datetime) VALUES (?, ?, now())", UUID.randomUUID().toString(), challenge))
                .as("a READY attempt still needs a repository or a pinned inline/VPCR version")
                .isInstanceOf(DataAccessException.class);
    }

    private String challenge(JdbcTemplate jdbc) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version,organization_id) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1, ?)",
                challenge, type, ORGANIZATION_ID);
        return challenge;
    }

    private UUID content(JdbcTemplate jdbc, String challengeId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO vpcr_content (id, challenge_id, title, description, diff, status,"
                + " version_number) VALUES (?, ?, 'Review', 'Statement', '[]', 'DRAFT', 1)",
                id, challengeId);
        return id;
    }

    private UUID version(JdbcTemplate jdbc, UUID content, String status, int number) {
        return version(jdbc, content, status, number, "JAVA");
    }

    private UUID version(JdbcTemplate jdbc, UUID content, String status, int number, String language) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO vpcr_content_version (id, content_id, version_number, status, title,"
                + " statement, language, pr_number, pr_title, pr_description, pr_author,"
                + " pr_state, pr_head_branch, pr_base_branch, diff) VALUES (?, ?, ?, ?, 'Review',"
                + " 'Statement', ?, 1, 'PR', 'Description', 'Author', 'OPEN', 'feature',"
                + " 'main', '[]')", id, content, number, status, language);
        return id;
    }

    private UUID submission(JdbcTemplate jdbc, UUID version) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO vpcr_submission (id, attempt_id, content_version_id,"
                + " content_version_number, content_snapshot, summary, decision, status, content_hash,"
                + " idempotency_key, submitted_at) VALUES (?, ?, ?, 1, '[]', null, 'APPROVE',"
                + " 'SUBMITTED', ?, null, now())", id, UUID.randomUUID().toString(), version,
                "a".repeat(64));
        return id;
    }

    private UUID finding(JdbcTemplate jdbc, UUID version) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO vpcr_expected_finding (id, version_id, title, severity, file_path,"
                + " explanation) VALUES (?, ?, 'Null check', 'BLOCKER', 'src/Main.java', null)",
                id, version);
        return id;
    }
}
