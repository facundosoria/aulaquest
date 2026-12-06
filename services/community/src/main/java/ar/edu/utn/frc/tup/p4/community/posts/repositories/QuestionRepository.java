package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ForumPostingContext;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostInsertCommand;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Creates questions and resolutions in existing forums. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class QuestionRepository {

    /** Shared forum lookup, optionally followed by a locking clause. */
    private static final String FORUM_SQL = """
            SELECT f.cohort_id, f.is_archived, c.status = 'READ_ONLY' AS read_only
            FROM forums f JOIN cohort_communities c ON c.cohort_id = f.cohort_id
            WHERE f.id = ? AND f.deleted_at IS NULL
            """;

    /** Transaction-bound PostgreSQL access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param template transaction-bound JDBC access
     */
    public QuestionRepository(final JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Resolves the cohort before calling remote membership.
     * @param forumId existing forum
     * @return forum context, absent if not provisioned
     */
    public Optional<ForumPostingContext> findForum(final UUID forumId) {
        return queryForum(forumId, "");
    }

    /**
     * Holds forum and community state against concurrent archiving.
     * @param forumId existing forum
     * @return current context, absent if removed
     */
    public Optional<ForumPostingContext> lockForum(final UUID forumId) {
        return queryForum(forumId, " FOR SHARE OF f, c");
    }

    /**
     * Inserts authorized post fields with the shared schema's initial defaults.
     * @param command parameters required to insert the post
     */
    public void insert(final PostInsertCommand command) {
        jdbc.update("""
                INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, challenge_id,
                                   title, content_markdown, author_role, content_format)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, command.postId(), command.forumId(), command.cohortId(), command.authorId(),
                command.postType(), command.challengeId(), command.title(), command.contentMarkdown(),
                command.authorRoleName(), command.contentFormat());
    }

    /**
     * Reads database defaults and the assigned canonical tags before commit.
     * @param postId post created in this transaction
     * @return created representation
     */
    public QuestionResponse created(final UUID postId) {
        final List<TagResponse> tags = jdbc.query("""
                SELECT t.id, t.name, t.normalized_name, t.usage_count
                FROM tags t JOIN post_tags pt ON pt.tag_id = t.id
                WHERE pt.post_id = ? ORDER BY t.normalized_name
                """, (row, index) -> new TagResponse(row.getObject("id", UUID.class), row.getString("name"),
                        row.getString("normalized_name"), row.getInt("usage_count")), postId);
        return jdbc.queryForObject("""
                SELECT id, forum_id, cohort_id, author_user_id, post_type, challenge_id, title, content_markdown,
                       status, score, answers_count, created_at, content_format
                FROM posts WHERE id = ?
                """, (row, index) -> new QuestionResponse(
                row.getObject("id", UUID.class), row.getObject("forum_id", UUID.class),
                row.getObject("cohort_id", UUID.class), row.getObject("author_user_id", UUID.class),
                row.getString("post_type"), row.getObject("challenge_id", UUID.class),
                row.getString("title"), row.getString("content_markdown"),
                row.getString("status"), List.copyOf(tags), row.getInt("score"), row.getInt("answers_count"),
                row.getTimestamp("created_at").toInstant(), row.getString("content_format")), postId);
    }

    private Optional<ForumPostingContext> queryForum(final UUID forumId, final String lockClause) {
        return jdbc.query(FORUM_SQL + lockClause,
                (row, index) -> new ForumPostingContext(row.getObject("cohort_id", UUID.class),
                        row.getBoolean("is_archived"), row.getBoolean("read_only")), forumId).stream().findFirst();
    }
}
