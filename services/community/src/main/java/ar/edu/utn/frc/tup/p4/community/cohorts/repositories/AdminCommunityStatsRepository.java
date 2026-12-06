package ar.edu.utn.frc.tup.p4.community.cohorts.repositories;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL repository computing activity counters in batch for admin community views.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AdminCommunityStatsRepository {

    /** Query counting visible posts, questions and unanswered questions per cohort. */
    private static final String POSTS_SUMMARY_SQL = """
            SELECT p.cohort_id,
                   count(p.id) AS posts_count,
                   count(CASE WHEN p.post_type = 'QUESTION' THEN 1 END) AS questions_count,
                   count(CASE WHEN p.post_type = 'QUESTION' AND NOT EXISTS (
                       SELECT 1 FROM post_answers a
                       WHERE a.post_id = p.id AND NOT a.is_deleted AND NOT a.is_hidden
                   ) THEN 1 END) AS questions_unanswered_count
            FROM posts p
            WHERE p.cohort_id IN (:cohortIds) AND NOT p.is_deleted AND p.status <> 'HIDDEN'
            GROUP BY p.cohort_id
            """;

    /** Query counting pending reports per cohort. */
    private static final String REPORTS_SUMMARY_SQL = """
            SELECT r.cohort_id, count(r.id) AS open_reports_count
            FROM content_reports r
            WHERE r.cohort_id IN (:cohortIds) AND r.status = 'PENDING'
            GROUP BY r.cohort_id
            """;

    /** Query counting distinct participants active in the last 7 days per cohort. */
    private static final String PARTICIPANTS_SUMMARY_SQL = """
            SELECT activity.cohort_id, count(DISTINCT activity.author_user_id) AS active_participants_7d
            FROM (
                SELECT p.cohort_id, p.author_user_id FROM posts p
                WHERE p.cohort_id IN (:cohortIds) AND p.created_at >= :since AND NOT p.is_deleted AND p.status <> 'HIDDEN'
                UNION
                SELECT p.cohort_id, a.author_user_id FROM post_answers a
                JOIN posts p ON p.id = a.post_id
                WHERE p.cohort_id IN (:cohortIds) AND a.created_at >= :since AND NOT a.is_deleted AND NOT a.is_hidden
                  AND NOT p.is_deleted AND p.status <> 'HIDDEN'
                UNION
                SELECT p.cohort_id, c.author_user_id FROM post_comments c
                JOIN posts p ON p.id = c.post_id
                WHERE p.cohort_id IN (:cohortIds) AND c.created_at >= :since AND NOT c.is_deleted AND NOT c.is_hidden
                  AND NOT p.is_deleted AND p.status <> 'HIDDEN'
            ) activity
            GROUP BY activity.cohort_id
            """;

    /** JDBC template for parameterized queries. */
    private final NamedParameterJdbcTemplate jdbcTemplate;

    /**
     * Constructs the repository.
     *
     * @param pJdbcTemplate named parameter JDBC template
     */
    public AdminCommunityStatsRepository(final NamedParameterJdbcTemplate pJdbcTemplate) {
        this.jdbcTemplate = pJdbcTemplate;
    }

    /**
     * Data carrier for community activity counters.
     *
     * @param postsCount total visible posts
     * @param questionsCount total questions
     * @param questionsUnansweredCount questions without visible answer
     * @param openReportsCount open reports waiting for resolution
     * @param activeParticipants7d distinct active participants in the last 7 days
     */
    public record CommunityCounters(
            long postsCount,
            long questionsCount,
            long questionsUnansweredCount,
            long openReportsCount,
            long activeParticipants7d
    ) {
        /**
         * Returns an empty counters instance.
         *
         * @return empty counters with all zero values
         */
        public static CommunityCounters empty() {
            return new CommunityCounters(0L, 0L, 0L, 0L, 0L);
        }
    }

    /**
     * Computes batch counters for a collection of cohort identifiers.
     *
     * @param cohortIds collection of cohort UUIDs
     * @param since timestamp threshold for active participants (e.g. 7 days ago)
     * @return map of cohortId to its activity counters
     */
    public Map<UUID, CommunityCounters> findCounters(final Collection<UUID> cohortIds, final Instant since) {
        if (cohortIds == null || cohortIds.isEmpty()) {
            return Map.of();
        }

        final Map<UUID, Long> postsCountMap = new HashMap<>();
        final Map<UUID, Long> questionsCountMap = new HashMap<>();
        final Map<UUID, Long> unansweredMap = new HashMap<>();
        final Map<UUID, Long> reportsMap = new HashMap<>();
        final Map<UUID, Long> participantsMap = new HashMap<>();

        final MapSqlParameterSource params = new MapSqlParameterSource("cohortIds", cohortIds);
        params.addValue("since", Timestamp.from(since));

        jdbcTemplate.query(POSTS_SUMMARY_SQL, params, rs -> {
            final UUID cohortId = rs.getObject("cohort_id", UUID.class);
            postsCountMap.put(cohortId, rs.getLong("posts_count"));
            questionsCountMap.put(cohortId, rs.getLong("questions_count"));
            unansweredMap.put(cohortId, rs.getLong("questions_unanswered_count"));
        });

        jdbcTemplate.query(REPORTS_SUMMARY_SQL, params, rs -> {
            final UUID cohortId = rs.getObject("cohort_id", UUID.class);
            reportsMap.put(cohortId, rs.getLong("open_reports_count"));
        });

        jdbcTemplate.query(PARTICIPANTS_SUMMARY_SQL, params, rs -> {
            final UUID cohortId = rs.getObject("cohort_id", UUID.class);
            participantsMap.put(cohortId, rs.getLong("active_participants_7d"));
        });

        return cohortIds.stream().collect(Collectors.toMap(
                Function.identity(),
                cohortId -> new CommunityCounters(
                        postsCountMap.getOrDefault(cohortId, 0L),
                        questionsCountMap.getOrDefault(cohortId, 0L),
                        unansweredMap.getOrDefault(cohortId, 0L),
                        reportsMap.getOrDefault(cohortId, 0L),
                        participantsMap.getOrDefault(cohortId, 0L)
                )
        ));
    }
}
