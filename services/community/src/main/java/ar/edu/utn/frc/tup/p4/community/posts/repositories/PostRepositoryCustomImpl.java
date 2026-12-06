package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Implementation of custom post database operations using transactional JDBC.
 */
@Repository
public class PostRepositoryCustomImpl implements PostRepositoryCustom {

    /** Transaction-bound PostgreSQL access. */
    private final JdbcTemplate jdbc;

    /**
     * Constructs the custom repository implementation.
     *
     * @param template JDBC template
     */
    public PostRepositoryCustomImpl(final JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int incrementAndGetViewsCount(final UUID postId) {
        final Integer views = jdbc.queryForObject(
                "UPDATE posts SET views_count = views_count + 1 WHERE id = ? RETURNING views_count",
                Integer.class, postId);
        return views != null ? views : 0;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int incrementAndGetAnswersCount(final UUID postId) {
        final Integer answers = jdbc.queryForObject(
                "UPDATE posts SET answers_count = answers_count + 1 WHERE id = ? RETURNING answers_count",
                Integer.class, postId);
        return answers != null ? answers : 0;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int decrementAndGetAnswersCount(final UUID postId) {
        final Integer answers = jdbc.queryForObject(
                "UPDATE posts SET answers_count = GREATEST(0, answers_count - 1) WHERE id = ? "
                        + "RETURNING answers_count",
                Integer.class, postId);
        return answers != null ? answers : 0;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public VoteCounts updateVoteCounters(final UUID postId, final int deltaScore,
                                         final int deltaUpvotes, final int deltaDownvotes) {
        return jdbc.queryForObject(
                "UPDATE posts SET score = score + ?, upvotes_count = upvotes_count + ?, "
                        + "downvotes_count = downvotes_count + ? "
                        + "WHERE id = ? RETURNING score, upvotes_count, downvotes_count",
                (rs, rowNum) -> new VoteCounts(
                        rs.getInt("score"),
                        rs.getInt("upvotes_count"),
                        rs.getInt("downvotes_count")
                ),
                deltaScore, deltaUpvotes, deltaDownvotes, postId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void adjustTagUsage(final UUID postId, final int delta) {
        jdbc.update("UPDATE tags SET usage_count = GREATEST(0, usage_count + ?) "
                + "WHERE id IN (SELECT tag_id FROM post_tags WHERE post_id = ?)", delta, postId);
    }
}
