package ar.edu.utn.frc.tup.p4.community.migrations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * Verifies that V18 adds post_agent_notes.is_rate_limited, false for the notes that already existed,
 * and allows one rate-limited note per mentioning message (issue 248).
 */
@Testcontainers(disabledWithoutDocker = true)
class AgentNoteRateLimitedMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private UUID cohortId;

    private UUID postId;

    private UUID authorId;

    /**
     * Migrates an empty database up to V4, where post_agent_notes is created, and loads a thread.
     *
     * @throws SQLException when the thread cannot be inserted
     */
    @BeforeEach
    void migrateUpToV4() throws SQLException {
        flyway("4").clean();
        flyway("4").migrate();
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        try (Connection c = connection()) {
            execute(c, "INSERT INTO cohort_communities (cohort_id, course_base_id, name) VALUES (?, ?, 'Cohorte')",
                    cohortId, UUID.randomUUID());
            execute(c, "INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Foro', ?)",
                    forumId, cohortId, authorId);
            execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown)"
                    + " VALUES (?, ?, ?, ?, 'Titulo', 'Contenido')", postId, cohortId, forumId, authorId);
        }
    }

    @Test
    void existingNotesAreNotRateLimited() throws SQLException {
        final UUID noteId = UUID.randomUUID();
        try (Connection c = connection()) {
            execute(c, "INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id,"
                            + " requested_by_user_id, status) VALUES (?, ?, ?, 'POST', ?, ?, 'LIMITED')",
                    noteId, cohortId, postId, UUID.randomUUID(), authorId);
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(isRateLimited(c, noteId)).isFalse();
        }
    }

    @Test
    void secondRateLimitedNoteForTheSameMessageIsRejected() throws SQLException {
        flyway(null).migrate();
        final UUID triggerId = UUID.randomUUID();
        try (Connection c = connection()) {
            insertNote(c, triggerId, true);

            assertThatThrownBy(() -> insertNote(c, triggerId, true))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_agent_notes_one_rate_limited");
        }
    }

    @Test
    void rateLimitedNotesOfDifferentMessagesAndOtherNotesOfTheSameMessageCoexist() throws SQLException {
        flyway(null).migrate();
        final UUID triggerId = UUID.randomUUID();
        try (Connection c = connection()) {
            insertNote(c, triggerId, true);
            insertNote(c, UUID.randomUUID(), true);
            // llm-service can still mark LIMITED a note of the same message: that one is not rate limited.
            insertNote(c, triggerId, false);

            try (PreparedStatement count = c.prepareStatement(
                    "SELECT count(*) FROM post_agent_notes WHERE trigger_id = ?")) {
                count.setObject(1, triggerId);
                try (ResultSet rows = count.executeQuery()) {
                    rows.next();
                    assertThat(rows.getInt(1)).isEqualTo(2);
                }
            }
        }
    }

    private void insertNote(final Connection c, final UUID triggerId, final boolean rateLimited)
            throws SQLException {
        execute(c, "INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id,"
                        + " requested_by_user_id, status, is_rate_limited) VALUES (?, ?, ?, 'POST', ?, ?, 'LIMITED', ?)",
                UUID.randomUUID(), cohortId, postId, triggerId, authorId, rateLimited);
    }

    private static boolean isRateLimited(final Connection c, final UUID noteId) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement(
                "SELECT is_rate_limited FROM post_agent_notes WHERE id = ?")) {
            statement.setObject(1, noteId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getBoolean(1);
            }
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
}
