package ar.edu.utn.frc.tup.p4.community.migrations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Verifies that the V1 Flyway migration builds the expected schema on a real PostgreSQL.
 */
@Testcontainers(disabledWithoutDocker = true)
class InitialSchemaMigrationTest {

    private static final List<String> EXPECTED_TABLES = List.of(
            "cohort_communities", "cohort_moderator_assignments", "forums", "tags", "posts",
            "post_tags", "post_answers", "post_comments", "post_attachments", "post_votes",
            "answer_votes", "content_reports", "moderation_audit_logs", "challenge_closures", "post_agent_notes",
            "challenge_releases", "content_revisions", "moderator_expiration_changes", "outbox_events",
            "processed_events", "report_reminder_deliveries", "challenge_release_deliveries");

    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FK_VIOLATION = "23503";
    private static final String CHECK_VIOLATION = "23514";

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private Flyway flyway;

    /**
     * Wipes the schema so every test starts from an empty database.
     */
    @BeforeEach
    void cleanDatabase() {
        flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();
        flyway.clean();
    }

    @Test
    void migrationCreatesAllTablesOnEmptyDatabase() throws SQLException {
        final MigrateResult result = flyway.migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(1);
        assertThat(publicTables()).containsExactlyInAnyOrderElementsOf(EXPECTED_TABLES);
    }

    @Test
    void organizationColumnsHaveNoDefaultAndRejectRowsWithoutAnOwner() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            for (final String table : List.of(
                    "cohort_communities", "challenge_closures", "outbox_events", "processed_events",
                    "report_reminder_deliveries", "challenge_release_deliveries")) {
                assertThat(columnDefault(c, table, "organization_id"))
                        .as("%s.organization_id default", table)
                        .isNull();
            }

            assertSqlState(() -> execute(c,
                    "INSERT INTO cohort_communities (cohort_id, course_base_id, name) VALUES (?, ?, 'Cohorte')",
                    UUID.randomUUID(), UUID.randomUUID()), "23502");
        }
    }

    @Test
    void spanishFullTextSearchMatchesStemmedTermsAndItsIndexIsUsableWithSeqscanOff() throws SQLException {
        flyway.migrate();
        try (Connection c = connection(); Statement st = c.createStatement()) {
            final UUID cohortId = insertCohort(c);
            final UUID forumId = insertForum(c, cohortId);
            insertPost(c, cohortId, forumId, "Cómo configurar los contenedores",
                    "Necesito ayuda con docker compose");

            assertThat(countMatches(c, "contenedor")).isEqualTo(1);
            assertThat(countMatches(c, "kubernetes")).isZero();

            st.execute("SET enable_seqscan = off");
            final StringBuilder plan = new StringBuilder();
            try (ResultSet rs = st.executeQuery("EXPLAIN SELECT id FROM posts "
                    + "WHERE search_vector @@ plainto_tsquery('spanish', 'contenedor')")) {
                while (rs.next()) {
                    plan.append(rs.getString(1)).append('\n');
                }
            }
            assertThat(plan.toString()).contains("idx_posts_search");
        }
    }

    @Test
    void attachmentLookupsByPostAreServedByTheirIndexWithSeqscanOff() throws SQLException {
        flyway.migrate();
        try (Connection c = connection(); Statement st = c.createStatement()) {
            st.execute("SET enable_seqscan = off");
            final String byPost = " FROM post_attachments WHERE post_id = '" + UUID.randomUUID() + "'";
            for (final String query : List.of("SELECT id" + byPost, "SELECT count(*)" + byPost)) {
                final StringBuilder plan = new StringBuilder();
                try (ResultSet rs = st.executeQuery("EXPLAIN " + query)) {
                    while (rs.next()) {
                        plan.append(rs.getString(1)).append('\n');
                    }
                }
                assertThat(plan.toString()).as(query).contains("idx_attachments_post");
            }
        }
    }

    @Test
    void forumFeedOrdersAreServedByTheirPartialIndexesWithoutSorting() throws SQLException {
        flyway.migrate();
        try (Connection c = connection(); Statement st = c.createStatement()) {
            final UUID cohortId = insertCohort(c);
            final UUID forumId = insertForum(c, cohortId);
            st.execute("INSERT INTO posts (cohort_id, forum_id, author_user_id, title, content_markdown, score, "
                    + "is_featured, created_at) SELECT '" + cohortId + "', '" + forumId + "', gen_random_uuid(), "
                    + "'t' || n, 'c', n % 50, n % 40 = 0, now() - n * interval '1 minute' "
                    + "FROM generate_series(1, 3000) n");
            st.execute("ANALYZE posts");
            st.execute("SET enable_seqscan = off");
            final String forumFeed = "SELECT id FROM posts WHERE cohort_id = '" + cohortId
                    + "' AND NOT is_deleted AND forum_id = '" + forumId + "' ORDER BY is_featured DESC, ";

            final String recent = plan(st, forumFeed + "created_at DESC, id LIMIT 20 OFFSET 800");
            final String popular = plan(st, forumFeed + "score DESC, created_at DESC, id LIMIT 20 OFFSET 800");

            assertThat(recent).contains("idx_posts_forum_recent").doesNotContain("Sort");
            assertThat(popular).contains("idx_posts_forum_popular").doesNotContain("Sort");
            assertThat(indexDefinition(st, "idx_posts_forum_recent")).contains(
                    "(cohort_id, forum_id, is_featured DESC, created_at DESC, id)", "WHERE (NOT is_deleted)");
            assertThat(indexDefinition(st, "idx_posts_forum_popular")).contains(
                    "(cohort_id, forum_id, is_featured DESC, score DESC, created_at DESC, id)",
                    "WHERE (NOT is_deleted)");
        }
    }

    @Test
    void onlyOneAcceptedAnswerIsAllowedPerPost() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID forumId = insertForum(c, cohortId);
            final UUID postId = insertPost(c, cohortId, forumId, "Titulo", "Contenido");

            insertAnswer(c, postId, true);
            insertAnswer(c, postId, false);

            assertThatThrownBy(() -> insertAnswer(c, postId, true))
                    .isInstanceOfSatisfying(SQLException.class,
                            e -> assertThat(e.getSQLState()).isEqualTo(UNIQUE_VIOLATION));
        }
    }

    @Test
    void voteValueOutsideOneAndMinusOneIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID postId = insertPost(c, cohortId, insertForum(c, cohortId), "Titulo", "Contenido");

            assertSqlState(() -> execute(c,
                    "INSERT INTO post_votes (post_id, user_id, vote_value) VALUES (?, ?, 2)",
                    postId, UUID.randomUUID()), CHECK_VIOLATION);
        }
    }

    @Test
    void duplicateNormalizedTagNameInSameCohortIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final String sql = "INSERT INTO tags (cohort_id, name, normalized_name, created_by_user_id) "
                    + "VALUES (?, 'Docker', 'docker', ?)";
            execute(c, sql, cohortId, UUID.randomUUID());

            assertSqlState(() -> execute(c, sql, cohortId, UUID.randomUUID()), UNIQUE_VIOLATION);
        }
    }

    @Test
    void deletingCohortCommunityCascadesToForumsPostsAndComments() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID postId = insertPost(c, cohortId, insertForum(c, cohortId), "Titulo", "Contenido");
            insertComment(c, cohortId, postId, null);

            execute(c, "DELETE FROM cohort_communities WHERE cohort_id = ?", cohortId);

            assertThat(count(c, "forums")).isZero();
            assertThat(count(c, "posts")).isZero();
            assertThat(count(c, "post_comments")).isZero();
        }
    }

    @Test
    void commentWhoseAnswerBelongsToAnotherPostIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID forumId = insertForum(c, cohortId);
            final UUID postId = insertPost(c, cohortId, forumId, "Uno", "Contenido");
            final UUID otherPostId = insertPost(c, cohortId, forumId, "Dos", "Contenido");
            final UUID answerOfOther = insertAnswerReturningId(c, otherPostId);

            assertSqlState(() -> insertComment(c, cohortId, postId, answerOfOther), FK_VIOLATION);
        }
    }

    @Test
    void commentWithCohortDifferentFromItsPostCohortIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID otherCohortId = insertCohort(c);
            final UUID postId = insertPost(c, cohortId, insertForum(c, cohortId), "Titulo", "Contenido");

            assertSqlState(() -> insertComment(c, otherCohortId, postId, null), FK_VIOLATION);
        }
    }

    @Test
    void commentWithoutAnswerIsAccepted() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID postId = insertPost(c, cohortId, insertForum(c, cohortId), "Titulo", "Contenido");

            insertComment(c, cohortId, postId, null);

            assertThat(count(c, "post_comments")).isEqualTo(1);
        }
    }

    @Test
    void invalidPostStatusIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID forumId = insertForum(c, cohortId);
            insertPost(c, cohortId, forumId, "Titulo", "Contenido");

            assertSqlState(() -> execute(c, "UPDATE posts SET status = 'BOGUS' WHERE forum_id = ?", forumId),
                    CHECK_VIOLATION);
        }
    }

    @Test
    void invalidCohortCommunityStatusIsRejected() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);

            assertSqlState(() -> execute(c,
                    "UPDATE cohort_communities SET status = 'BOGUS' WHERE cohort_id = ?", cohortId),
                    CHECK_VIOLATION);
        }
    }

    @Test
    void challengeClosureForCohortWithoutCommunityIsAccepted() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            execute(c, "INSERT INTO challenge_closures (organization_id, user_id, challenge_id, cohort_id, "
                    + "closed_at, source_event_type) VALUES (?, ?, ?, ?, now(), 'CHALLENGE_COMPLETED')",
                    ORGANIZATION_ID, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

            assertThat(count(c, "challenge_closures")).isEqualTo(1);
        }
    }

    @Test
    void v2AppliesOnTopOfAnAlreadyMigratedV1() throws SQLException {
        final MigrateResult v1Only = migrateTo("1");
        assertThat(v1Only.success).isTrue();
        assertThat(publicTables()).doesNotContain("challenge_releases");

        final MigrateResult v2 = migrateTo("2");

        assertThat(v2.success).isTrue();
        assertThat(v2.migrationsExecuted).isEqualTo(1);
        assertThat(publicTables()).contains("challenge_releases");
    }

    @Test
    void v3DropsExpiredClosuresAndRejectsThemFromThenOn() throws SQLException {
        migrateTo("2");
        final String insert = "INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, closed_at, "
                + "source_event_type) VALUES (?, ?, ?, now(), ?)";
        try (Connection c = connection()) {
            execute(c, insert, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "ATTEMPT_EXPIRED");
            execute(c, insert, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "CHALLENGE_COMPLETED");
        }

        final MigrateResult v3 = migrateTo("3");

        assertThat(v3.success).isTrue();
        assertThat(v3.migrationsExecuted).isEqualTo(1);
        try (Connection c = connection()) {
            assertThat(count(c, "challenge_closures")).isEqualTo(1);
            assertSqlState(() -> execute(c, insert, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    "ATTEMPT_EXPIRED"), CHECK_VIOLATION);
        }
    }

    @Test
    void v4AddsAgentNotesAndAcceptsThemAsReportAndAuditTargets() throws SQLException {
        migrateTo("3");
        try (Connection c = connection()) {
            final UUID cohortId = insertCohortBeforeOrganizationIsolation(c);
            assertSqlState(() -> execute(c, "INSERT INTO content_reports (cohort_id, target_type, target_id, "
                    + "reporter_user_id, reason) VALUES (?, 'AGENT_NOTE', ?, ?, 'OTHER')",
                    cohortId, UUID.randomUUID(), UUID.randomUUID()), CHECK_VIOLATION);
        }

        final MigrateResult v4 = migrateTo("4");

        assertThat(v4.success).isTrue();
        assertThat(v4.migrationsExecuted).isEqualTo(1);
        assertThat(publicTables()).contains("post_agent_notes");
        try (Connection c = connection()) {
            final UUID cohortId = insertCohortBeforeOrganizationIsolation(c);
            execute(c, "INSERT INTO content_reports (cohort_id, target_type, target_id, reporter_user_id, reason) "
                    + "VALUES (?, 'AGENT_NOTE', ?, ?, 'OTHER')", cohortId, UUID.randomUUID(), UUID.randomUUID());
            execute(c, "INSERT INTO moderation_audit_logs (cohort_id, moderator_user_id, moderator_system_role, "
                    + "action, target_type, target_id, reason) VALUES (?, ?, 'PROFESSOR', 'HIDE_CONTENT', "
                    + "'AGENT_NOTE', ?, 'Incorrecta')", cohortId, UUID.randomUUID(), UUID.randomUUID());
            assertThat(count(c, "content_reports")).isEqualTo(1);
            assertThat(count(c, "moderation_audit_logs")).isEqualTo(1);
        }
    }

    @Test
    void agentNotesAllowOnePendingNotePerMessageAndCheckTheirThread() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = insertCohort(c);
            final UUID postId = insertPost(c, cohortId, insertForum(c, cohortId), "Records", "@agente");
            final String insert = "INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id, "
                    + "requested_by_user_id, status) VALUES (?, ?, ?, ?, ?, ?, ?)";
            execute(c, insert, UUID.randomUUID(), cohortId, postId, "POST", postId, UUID.randomUUID(), "PENDING");

            assertSqlState(() -> execute(c, insert, UUID.randomUUID(), cohortId, postId, "POST", postId,
                    UUID.randomUUID(), "PENDING"), UNIQUE_VIOLATION);
            execute(c, insert, UUID.randomUUID(), cohortId, postId, "POST", postId, UUID.randomUUID(), "READY");
            assertSqlState(() -> execute(c, insert, UUID.randomUUID(), cohortId, postId, "POST", postId,
                    UUID.randomUUID(), "ANSWERED"), CHECK_VIOLATION);
            assertSqlState(() -> execute(c, insert, UUID.randomUUID(), cohortId, postId, "THREAD", postId,
                    UUID.randomUUID(), "READY"), CHECK_VIOLATION);
            assertSqlState(() -> execute(c, insert, UUID.randomUUID(), insertCohort(c), postId, "POST", postId,
                    UUID.randomUUID(), "READY"), FK_VIOLATION);
            assertThat(count(c, "post_agent_notes")).isEqualTo(2);
        }
    }

    @Test
    void challengeReleaseIsUniquePerCohortAndChallengeAndNeedsNoCommunity() throws SQLException {
        flyway.migrate();
        try (Connection c = connection()) {
            final UUID cohortId = UUID.randomUUID();
            final UUID challengeId = UUID.randomUUID();
            final String insert = "INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) "
                    + "VALUES (?, ?, now())";
            execute(c, insert, cohortId, challengeId);
            execute(c, insert, cohortId, UUID.randomUUID());
            execute(c, insert, UUID.randomUUID(), challengeId);

            assertSqlState(() -> execute(c, insert, cohortId, challengeId), UNIQUE_VIOLATION);
            execute(c, insert + " ON CONFLICT DO NOTHING", cohortId, challengeId);
            assertThat(count(c, "challenge_releases")).isEqualTo(3);
        }
    }

    // Applies the migrations up to the given version, leaving the later ones pending.
    private static MigrateResult migrateTo(final String version) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(version)
                .load()
                .migrate();
    }

    private static Connection connection() throws SQLException {
        return java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static List<String> publicTables() throws SQLException {
        final List<String> tables = new ArrayList<>();
        try (Connection c = connection();
                PreparedStatement ps = c.prepareStatement("SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
                        + "AND table_name <> 'flyway_schema_history'");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    private static int countMatches(final Connection c, final String term) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT count(*) FROM posts WHERE search_vector @@ plainto_tsquery('spanish', ?)")) {
            ps.setString(1, term);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static String plan(final Statement st, final String query) throws SQLException {
        final StringBuilder plan = new StringBuilder();
        try (ResultSet rs = st.executeQuery("EXPLAIN " + query)) {
            while (rs.next()) {
                plan.append(rs.getString(1)).append('\n');
            }
        }
        return plan.toString();
    }

    private static String indexDefinition(final Statement st, final String index) throws SQLException {
        try (ResultSet rs = st.executeQuery("SELECT indexdef FROM pg_indexes WHERE indexname = '" + index + "'")) {
            return rs.next() ? rs.getString(1) : "";
        }
    }

    private static UUID insertCohort(final Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) "
                        + "VALUES (?, ?, 'Cohorte', ?) RETURNING cohort_id")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, UUID.randomUUID());
            ps.setObject(3, ORGANIZATION_ID);
            return queryUuid(ps);
        }
    }

    // Before organization isolation the cohort has no organization column yet.
    private static UUID insertCohortBeforeOrganizationIsolation(final Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO cohort_communities (cohort_id, course_base_id, name) VALUES (?, ?, 'Cohorte') "
                        + "RETURNING cohort_id")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, UUID.randomUUID());
            return queryUuid(ps);
        }
    }

    private static UUID insertForum(final Connection c, final UUID cohortId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO forums (cohort_id, title, created_by_user_id) VALUES (?, 'Foro', ?) RETURNING id")) {
            ps.setObject(1, cohortId);
            ps.setObject(2, UUID.randomUUID());
            return queryUuid(ps);
        }
    }

    private static UUID insertPost(final Connection c, final UUID cohortId, final UUID forumId,
            final String title, final String content) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO posts (cohort_id, forum_id, author_user_id, title, content_markdown) "
                        + "VALUES (?, ?, ?, ?, ?) RETURNING id")) {
            ps.setObject(1, cohortId);
            ps.setObject(2, forumId);
            ps.setObject(3, UUID.randomUUID());
            ps.setString(4, title);
            ps.setString(5, content);
            return queryUuid(ps);
        }
    }

    private static void insertAnswer(final Connection c, final UUID postId, final boolean accepted)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO post_answers (post_id, author_user_id, content_markdown, is_accepted) "
                        + "VALUES (?, ?, 'Respuesta', ?)")) {
            ps.setObject(1, postId);
            ps.setObject(2, UUID.randomUUID());
            ps.setBoolean(3, accepted);
            ps.executeUpdate();
        }
    }

    private static UUID insertAnswerReturningId(final Connection c, final UUID postId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO post_answers (post_id, author_user_id, content_markdown) "
                        + "VALUES (?, ?, 'Respuesta') RETURNING id")) {
            ps.setObject(1, postId);
            ps.setObject(2, UUID.randomUUID());
            return queryUuid(ps);
        }
    }

    private static void insertComment(final Connection c, final UUID cohortId, final UUID postId,
            final UUID answerId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO post_comments (cohort_id, post_id, answer_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, 'Comentario')")) {
            ps.setObject(1, cohortId);
            ps.setObject(2, postId);
            ps.setObject(3, answerId);
            ps.setObject(4, UUID.randomUUID());
            ps.executeUpdate();
        }
    }

    private static void execute(final Connection c, final String sql, final Object... params)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        }
    }

    private static int count(final Connection c, final String table) throws SQLException {
        try (Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String columnDefault(final Connection c, final String table, final String column)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT column_default FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Missing column " + table + "." + column);
                }
                return rs.getString(1);
            }
        }
    }

    private static void assertSqlState(final ThrowingCallable action, final String sqlState) {
        assertThatThrownBy(action).isInstanceOfSatisfying(SQLException.class,
                e -> assertThat(e.getSQLState()).isEqualTo(sqlState));
    }

    private static UUID queryUuid(final PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getObject(1, UUID.class);
        }
    }
}
