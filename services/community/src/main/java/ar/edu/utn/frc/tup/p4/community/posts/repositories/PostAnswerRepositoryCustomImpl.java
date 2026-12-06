package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Implementation of custom answer database operations using transactional JDBC.
 */
@Repository
public class PostAnswerRepositoryCustomImpl implements PostAnswerRepositoryCustom {

    /** Transaction-bound PostgreSQL access. */
    private final JdbcTemplate jdbc;

    /**
     * Constructs the custom repository implementation.
     *
     * @param template JDBC template
     */
    public PostAnswerRepositoryCustomImpl(final JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public VoteCounts updateVoteCounters(final UUID answerId, final int deltaScore,
                                         final int deltaUpvotes, final int deltaDownvotes) {
        return jdbc.queryForObject(
                "UPDATE post_answers SET score = score + ?, upvotes_count = upvotes_count + ?, "
                        + "downvotes_count = downvotes_count + ? "
                        + "WHERE id = ? RETURNING score, upvotes_count, downvotes_count",
                (rs, rowNum) -> new VoteCounts(
                        rs.getInt("score"),
                        rs.getInt("upvotes_count"),
                        rs.getInt("downvotes_count")
                ),
                deltaScore, deltaUpvotes, deltaDownvotes, answerId);
    }
}
