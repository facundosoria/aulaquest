package ar.edu.utn.frc.tup.p4.community.forums.repositories;

import ar.edu.utn.frc.tup.p4.community.forums.domain.PostTagContext;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL operations for tag acquisition, association and autocomplete. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class TagRepository {

    /** Narrows a tag counter update to a post moderation has not hidden; binds the post id. */
    private static final String COUNTED_POST =
            " AND EXISTS (SELECT 1 FROM posts p WHERE p.id = ? AND p.status <> 'HIDDEN')";

    /** Uses the datasource bound to the caller's transaction. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param template transactional JDBC access
     */
    public TagRepository(final JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Locks the post and holds its community against concurrent archiving.
     * @param postId post to associate
     * @return persisted ownership, absent for a missing or deleted post
     */
    public Optional<PostTagContext> lockPost(final UUID postId) {
        return jdbc.query("""
                SELECT p.cohort_id, p.author_user_id, c.status = 'READ_ONLY' AS read_only
                FROM posts p JOIN cohort_communities c ON c.cohort_id = p.cohort_id
                WHERE p.id = ? AND NOT p.is_deleted
                FOR UPDATE OF p FOR SHARE OF c
                """, (row, index) -> new PostTagContext(row.getObject("cohort_id", UUID.class),
                        row.getObject("author_user_id", UUID.class), row.getBoolean("read_only")), postId)
                .stream().findFirst();
    }

    /**
     * Inserts if absent, then reads in a new statement for conflict visibility.
     * @param cohortId owning cohort
     * @param name canonical name
     * @param authorId creator from the persisted post
     * @return existing or newly created tag id
     */
    public UUID acquire(final UUID cohortId, final String name, final UUID authorId) {
        jdbc.update("""
                INSERT INTO tags (cohort_id, name, normalized_name, created_by_user_id)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (cohort_id, normalized_name) DO NOTHING
                """, cohortId, name, name, authorId);
        return jdbc.queryForObject("SELECT id FROM tags WHERE cohort_id = ? AND normalized_name = ?",
                UUID.class, cohortId, name);
    }

    /**
     * Counts only newly inserted associations, including concurrent retries.
     * A hidden post keeps the link but does not count (HU-C6.2-T15).
     * @param postId persisted post
     * @param tagId tag acquired in that post's cohort
     */
    public void associate(final UUID postId, final UUID tagId) {
        final int inserted = jdbc.update("""
                INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)
                ON CONFLICT (post_id, tag_id) DO NOTHING
                """, postId, tagId);
        if (inserted != 0) {
            jdbc.update("UPDATE tags SET usage_count = usage_count + 1 WHERE id = ?" + COUNTED_POST,
                    tagId, postId);
        }
    }

    /**
     * Finds currently associated tag IDs and normalized names for a post.
     * @param postId post identifier
     * @return map of normalized tag name to tag UUID
     */
    public Map<String, UUID> findAssignedTags(final UUID postId) {
        return jdbc.query("""
                SELECT t.id, t.normalized_name FROM tags t
                JOIN post_tags pt ON pt.tag_id = t.id
                WHERE pt.post_id = ?
                """, rs -> {
                    final Map<String, UUID> map = new HashMap<>();
                    while (rs.next()) {
                        map.put(rs.getString("normalized_name"), rs.getObject("id", UUID.class));
                    }
                    return map;
                }, postId);
    }

    /**
     * Disassociates a tag from a post and decrements its usage count atomically,
     * unless the post is hidden and was not counted.
     * @param postId post identifier
     * @param tagId tag identifier
     */
    public void disassociate(final UUID postId, final UUID tagId) {
        final int deleted = jdbc.update(
                "DELETE FROM post_tags WHERE post_id = ? AND tag_id = ?", postId, tagId);
        if (deleted != 0) {
            jdbc.update("UPDATE tags SET usage_count = GREATEST(0, usage_count - 1) WHERE id = ?"
                    + COUNTED_POST, tagId, postId);
        }
    }

    /**
     * Decrements, never below zero, the usage count of every tag of a post.
     * @param postId post whose tags stop counting it
     */
    public void releaseUsage(final UUID postId) {
        jdbc.update("""
                UPDATE tags SET usage_count = GREATEST(0, usage_count - 1)
                WHERE id IN (SELECT tag_id FROM post_tags WHERE post_id = ?)
                """, postId);
    }

    /**
     * Finds at most twenty suggestions; LIKE metacharacters remain literal.
     * @param cohortId owning cohort
     * @param prefix normalized prefix, empty for popular tags, which skip tags no post uses
     * @return suggestions by usage descending, then canonical name
     */
    public List<TagResponse> suggest(final UUID cohortId, final String prefix) {
        final String escaped = prefix.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        final int minUsage = prefix.isEmpty() ? 1 : 0;
        return jdbc.query("""
                SELECT id, name, normalized_name, usage_count FROM tags
                WHERE cohort_id = ? AND normalized_name LIKE ? ESCAPE '!' AND usage_count >= ?
                ORDER BY usage_count DESC, normalized_name ASC LIMIT 20
                """, (row, index) -> new TagResponse(row.getObject("id", UUID.class), row.getString("name"),
                        row.getString("normalized_name"), row.getInt("usage_count")), cohortId, escaped + "%",
                minUsage);
    }
}
