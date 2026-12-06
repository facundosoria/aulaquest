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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Verifies that V17 adds the nullable {@code posts.author_role} column, leaves existing rows
 * without a role and only accepts the values of {@code CommunityRole} (issue 257).
 */
@Testcontainers(disabledWithoutDocker = true)
class PostAuthorRoleMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private UUID cohortId;

    private UUID forumId;

    private UUID authorId;

    /**
     * Migrates an empty database up to V16, before the column exists.
     */
    @BeforeEach
    void migrateUpToV16() {
        flyway("16").clean();
        flyway("16").migrate();
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
    }

    @Test
    void addsTheNullableColumn() throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection();
                PreparedStatement statement = c.prepareStatement("""
                        SELECT data_type, character_maximum_length, is_nullable
                        FROM information_schema.columns
                        WHERE table_name = 'posts' AND column_name = 'author_role'
                        """);
                ResultSet rows = statement.executeQuery()) {
            assertThat(rows.next()).as("posts.author_role exists").isTrue();
            assertThat(rows.getString("data_type")).isEqualTo("character varying");
            assertThat(rows.getInt("character_maximum_length")).isEqualTo(30);
            assertThat(rows.getString("is_nullable")).isEqualTo("YES");
        }
    }

    @Test
    void postsCreatedBeforeTheMigrationKeepANullRole() throws SQLException {
        final UUID legacy;
        try (Connection c = connection()) {
            insertCohortAndForum(c);
            legacy = insertPost(c, null);
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(roleOf(c, legacy)).isNull();
        }
    }

    @Test
    void acceptsANullRole() throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            insertCohortAndForum(c);
            assertThat(roleOf(c, insertPost(c, null))).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY", "STUDENT_MODERATOR",
        "STUDENT", "NONE"})
    void acceptsEveryCommunityRole(final String role) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            insertCohortAndForum(c);
            assertThat(roleOf(c, insertPost(c, role))).isEqualTo(role);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEACHER", "student", ""})
    void rejectsAValueThatIsNotACommunityRole(final String role) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            insertCohortAndForum(c);
            assertThatThrownBy(() -> insertPost(c, role))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_posts_author_role");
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
        execute(c, "INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id)"
                + " VALUES (?, ?, 'Cohorte', ?)", cohortId, UUID.randomUUID(), UUID.randomUUID());
        execute(c, "INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Foro', ?)",
                forumId, cohortId, authorId);
    }

    /** Inserts through the legacy shape while the column does not exist yet. */
    private UUID insertPost(final Connection c, final String role) throws SQLException {
        final UUID postId = UUID.randomUUID();
        if (hasAuthorRole(c)) {
            execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown,"
                    + " author_role) VALUES (?, ?, ?, ?, 'Titulo', 'Contenido', ?)",
                    postId, cohortId, forumId, authorId, role);
        } else {
            execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown)"
                    + " VALUES (?, ?, ?, ?, 'Titulo', 'Contenido')", postId, cohortId, forumId, authorId);
        }
        return postId;
    }

    private static boolean hasAuthorRole(final Connection c) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("""
                SELECT 1 FROM information_schema.columns
                WHERE table_name = 'posts' AND column_name = 'author_role'
                """);
                ResultSet rows = statement.executeQuery()) {
            return rows.next();
        }
    }

    private static String roleOf(final Connection c, final UUID postId) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT author_role FROM posts WHERE id = ?")) {
            statement.setObject(1, postId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getString(1);
            }
        }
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
