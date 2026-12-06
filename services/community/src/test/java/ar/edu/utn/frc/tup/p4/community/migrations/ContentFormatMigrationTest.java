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
 * Verifies that V22 adds {@code content_format} to posts, answers, comments and revisions, keeps every
 * existing row as it was shown (Markdown, and plain text for comments) and only accepts the formats each
 * kind of content allows.
 */
@Testcontainers(disabledWithoutDocker = true)
class ContentFormatMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private UUID cohortId;

    private UUID forumId;

    private UUID authorId;

    private UUID postId;

    /**
     * Migrates an empty database up to V21, before the columns exist, and seeds a thread.
     *
     * @throws SQLException when the seed cannot be written
     */
    @BeforeEach
    void migrateUpToV21() throws SQLException {
        flyway("21").clean();
        flyway("21").migrate();
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        postId = UUID.randomUUID();
        try (Connection c = connection()) {
            execute(c, "INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id)"
                    + " VALUES (?, ?, 'Cohorte', ?)", cohortId, UUID.randomUUID(), UUID.randomUUID());
            execute(c, "INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Foro', ?)",
                    forumId, cohortId, authorId);
            execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown)"
                    + " VALUES (?, ?, ?, ?, 'Titulo', 'Contenido')", postId, cohortId, forumId, authorId);
        }
    }

    @Test
    void addsTheNotNullColumnToEveryTable() throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            for (final String[] column : new String[][] {
                {"posts", "content_format"}, {"post_answers", "content_format"},
                {"post_comments", "content_format"}, {"content_revisions", "previous_content_format"}}) {
                try (PreparedStatement statement = c.prepareStatement("""
                        SELECT data_type, character_maximum_length, is_nullable
                        FROM information_schema.columns WHERE table_name = ? AND column_name = ?
                        """)) {
                    statement.setString(1, column[0]);
                    statement.setString(2, column[1]);
                    try (ResultSet rows = statement.executeQuery()) {
                        assertThat(rows.next()).as(column[0] + "." + column[1] + " exists").isTrue();
                        assertThat(rows.getString("data_type")).isEqualTo("character varying");
                        assertThat(rows.getInt("character_maximum_length")).isEqualTo(16);
                        assertThat(rows.getString("is_nullable")).isEqualTo("NO");
                    }
                }
            }
        }
    }

    @Test
    void rowsCreatedBeforeTheMigrationKeepTheFormatTheyWereShownIn() throws SQLException {
        final UUID answerId = UUID.randomUUID();
        final UUID commentId = UUID.randomUUID();
        final UUID postRevision = UUID.randomUUID();
        final UUID answerRevision = UUID.randomUUID();
        final UUID commentRevision = UUID.randomUUID();
        try (Connection c = connection()) {
            execute(c, "INSERT INTO post_answers (id, post_id, author_user_id, content_markdown)"
                    + " VALUES (?, ?, ?, 'Respuesta')", answerId, postId, authorId);
            execute(c, "INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text)"
                    + " VALUES (?, ?, ?, ?, 'un * suelto')", commentId, cohortId, postId, authorId);
            insertRevisionBeforeV22(c, postRevision, "POST");
            insertRevisionBeforeV22(c, answerRevision, "ANSWER");
            insertRevisionBeforeV22(c, commentRevision, "COMMENT");
        }

        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThat(scalar(c, "SELECT content_format FROM posts WHERE id = ?", postId)).isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT content_format FROM post_answers WHERE id = ?", answerId))
                    .isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT content_format FROM post_comments WHERE id = ?", commentId))
                    .isEqualTo("TEXT");
            assertThat(scalar(c, "SELECT previous_content_format FROM content_revisions WHERE id = ?",
                    postRevision)).isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT previous_content_format FROM content_revisions WHERE id = ?",
                    answerRevision)).isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT previous_content_format FROM content_revisions WHERE id = ?",
                    commentRevision)).isEqualTo("TEXT");
        }
    }

    @Test
    void aWriterThatDoesNotKnowTheColumnGetsTheFormatItImplied() throws SQLException {
        flyway(null).migrate();
        final UUID answerId = UUID.randomUUID();
        final UUID commentId = UUID.randomUUID();
        final UUID revisionId = UUID.randomUUID();

        try (Connection c = connection()) {
            execute(c, "INSERT INTO post_answers (id, post_id, author_user_id, content_markdown)"
                    + " VALUES (?, ?, ?, 'Respuesta')", answerId, postId, authorId);
            execute(c, "INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text)"
                    + " VALUES (?, ?, ?, ?, 'texto')", commentId, cohortId, postId, authorId);
            insertRevisionBeforeV22(c, revisionId, "POST");

            assertThat(scalar(c, "SELECT content_format FROM posts WHERE id = ?", postId)).isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT content_format FROM post_answers WHERE id = ?", answerId))
                    .isEqualTo("MARKDOWN");
            assertThat(scalar(c, "SELECT content_format FROM post_comments WHERE id = ?", commentId))
                    .isEqualTo("TEXT");
            assertThat(scalar(c, "SELECT previous_content_format FROM content_revisions WHERE id = ?", revisionId))
                    .isEqualTo("MARKDOWN");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"MARKDOWN", "HTML"})
    void postsAndAnswersAcceptMarkdownAndHtml(final String format) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            final UUID otherPost = UUID.randomUUID();
            insertPost(c, otherPost, format);
            insertAnswer(c, UUID.randomUUID(), format);
            assertThat(scalar(c, "SELECT content_format FROM posts WHERE id = ?", otherPost)).isEqualTo(format);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEXT", "html", "PDF", ""})
    void postsAndAnswersRejectAnyOtherFormat(final String format) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThatThrownBy(() -> insertPost(c, UUID.randomUUID(), format))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_posts_content_format");
            assertThatThrownBy(() -> insertAnswer(c, UUID.randomUUID(), format))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_post_answers_content_format");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"MARKDOWN", "TEXT"})
    void commentsAcceptMarkdownAndText(final String format) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            final UUID commentId = UUID.randomUUID();
            insertComment(c, commentId, format);
            assertThat(scalar(c, "SELECT content_format FROM post_comments WHERE id = ?", commentId))
                    .isEqualTo(format);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"HTML", "markdown", ""})
    void commentsRejectAnyOtherFormat(final String format) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThatThrownBy(() -> insertComment(c, UUID.randomUUID(), format))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_post_comments_content_format");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"MARKDOWN", "HTML", "TEXT"})
    void revisionsAcceptTheFormatOfAnyKindOfContent(final String format) throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            final UUID revisionId = UUID.randomUUID();
            insertRevision(c, revisionId, format);
            assertThat(scalar(c, "SELECT previous_content_format FROM content_revisions WHERE id = ?", revisionId))
                    .isEqualTo(format);
        }
    }

    @Test
    void revisionsRejectAnUnknownFormat() throws SQLException {
        flyway(null).migrate();

        try (Connection c = connection()) {
            assertThatThrownBy(() -> insertRevision(c, UUID.randomUUID(), "PDF"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_content_revisions_previous_content_format");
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

    private void insertPost(final Connection c, final UUID id, final String format) throws SQLException {
        execute(c, "INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown,"
                + " content_format) VALUES (?, ?, ?, ?, 'Titulo', 'Contenido', ?)",
                id, cohortId, forumId, authorId, format);
    }

    private void insertAnswer(final Connection c, final UUID id, final String format) throws SQLException {
        execute(c, "INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, content_format)"
                + " VALUES (?, ?, ?, 'Respuesta', ?)", id, postId, authorId, format);
    }

    private void insertComment(final Connection c, final UUID id, final String format) throws SQLException {
        execute(c, "INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text,"
                + " content_format) VALUES (?, ?, ?, ?, 'texto', ?)", id, cohortId, postId, authorId, format);
    }

    private void insertRevision(final Connection c, final UUID id, final String format) throws SQLException {
        execute(c, "INSERT INTO content_revisions (id, cohort_id, target_type, target_id, previous_content,"
                + " editor_user_id, previous_content_format) VALUES (?, ?, 'POST', ?, 'antes', ?, ?)",
                id, cohortId, postId, authorId, format);
    }

    /** The shape every writer had before V22: no format column. */
    private void insertRevisionBeforeV22(final Connection c, final UUID id, final String targetType)
            throws SQLException {
        execute(c, "INSERT INTO content_revisions (id, cohort_id, target_type, target_id, previous_content,"
                + " editor_user_id) VALUES (?, ?, ?, ?, 'antes', ?)", id, cohortId, targetType, postId, authorId);
    }

    private static String scalar(final Connection c, final String sql, final UUID id) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setObject(1, id);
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
