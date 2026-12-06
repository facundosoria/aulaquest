package ar.edu.utn.frc.tup.p4.community.migrations;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Verifies that V7 recounts answers_count and usage_count left stale (issue 117), and that V10
 * leaves hidden posts out of usage_count (HU-C6.2-T15).
 */
@Testcontainers(disabledWithoutDocker = true)
class CounterRecountMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private UUID cohortId;

    private UUID forumId;

    private UUID authorId;

    /**
     * Migrates an empty database up to V4, before the recount exists.
     */
    @BeforeEach
    void migrateUpToV4() {
        flyway("4").clean();
        flyway("4").migrate();
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
    }

    @Test
    void recountsAnswersWithoutTheDeletedOnes() throws SQLException {
        final UUID postId;
        try (Connection c = connection()) {
            insertCohortAndForum(c);
            postId = insertPost(c, false, 3);
            insertAnswer(c, postId, false);
            insertAnswer(c, postId, true);
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(intValue(c, "SELECT answers_count FROM posts WHERE id = ?", postId)).isEqualTo(1);
        }
    }

    @Test
    void recountsTagUsageWithoutTheDeletedPosts() throws SQLException {
        final UUID tagId = UUID.randomUUID();
        try (Connection c = connection()) {
            insertCohortAndForum(c);
            execute(c, "INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)"
                    + " VALUES (?, ?, 'Java', 'java', ?, 5)", tagId, cohortId, authorId);
            execute(c, "INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", insertPost(c, false, 0), tagId);
            execute(c, "INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", insertPost(c, true, 0), tagId);
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(intValue(c, "SELECT usage_count FROM tags WHERE id = ?", tagId)).isEqualTo(1);
        }
    }

    @Test
    void recountsTagUsageWithoutTheHiddenPosts() throws SQLException {
        final UUID tagId = UUID.randomUUID();
        try (Connection c = connection()) {
            insertCohortAndForum(c);
            execute(c, "INSERT INTO tags (id, cohort_id, name, normalized_name, created_by_user_id, usage_count)"
                    + " VALUES (?, ?, 'Java', 'java', ?, 2)", tagId, cohortId, authorId);
            final UUID hidden = insertPost(c, false, 0);
            execute(c, "UPDATE posts SET status = 'HIDDEN' WHERE id = ?", hidden);
            execute(c, "INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", insertPost(c, false, 0), tagId);
            execute(c, "INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", hidden, tagId);
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(intValue(c, "SELECT usage_count FROM tags WHERE id = ?", tagId)).isEqualTo(1);
        }
    }

    private Flyway flyway(final String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .outOfOrder(true)
                .target(target == null ? "latest" : target)
                .load();
    }

    private void insertCohortAndForum(final Connection c) throws SQLException {
        execute(c, "INSERT INTO cohort_communities (cohort_id, course_base_id, name) VALUES (?, ?, 'Cohorte')",
                cohortId, UUID.randomUUID());
        execute(c, "INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Foro', ?)",
                forumId, cohortId, authorId);
    }

    private UUID insertPost(final Connection c, final boolean deleted, final int answersCount)
            throws SQLException {
        final UUID postId = UUID.randomUUID();
        execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown,"
                        + " is_deleted, answers_count) VALUES (?, ?, ?, ?, 'Titulo', 'Contenido', ?, ?)",
                postId, cohortId, forumId, authorId, deleted, answersCount);
        return postId;
    }

    private void insertAnswer(final Connection c, final UUID postId, final boolean deleted) throws SQLException {
        execute(c, "INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_deleted)"
                + " VALUES (?, ?, ?, 'Respuesta', ?)", UUID.randomUUID(), postId, authorId, deleted);
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void execute(final Connection c, final String sql, final Object... args) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            statement.executeUpdate();
        }
    }

    private static int intValue(final Connection c, final String sql, final UUID id) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setObject(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
