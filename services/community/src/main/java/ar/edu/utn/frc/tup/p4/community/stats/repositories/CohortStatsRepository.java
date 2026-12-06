package ar.edu.utn.frc.tup.p4.community.stats.repositories;

import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortSummaryData;
import ar.edu.utn.frc.tup.p4.community.stats.domain.GlobalActivity;
import ar.edu.utn.frc.tup.p4.community.stats.domain.UserParticipation;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Read-only SQL aggregate of cohort and global community indicators. Statements
 * compute indicators and count rows without returning sensitive content or author identities.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class CohortStatsRepository {

    /** Prefix for CTE queries. */
    private static final String WITH_CLAUSE = "WITH ";

    /** Common CTE for visible posts (hidden by moderation or deleted do not count). */
    private static final String VISIBLE_POSTS_CTE = "visible_posts AS ("
            + "SELECT p.id, p.post_type, p.created_at, p.author_user_id "
            + "FROM posts p WHERE p.cohort_id = :cohort AND NOT p.is_deleted AND p.status <> 'HIDDEN')";

    /** Common CTE for visible answers joining visible posts. */
    private static final String VISIBLE_ANSWERS_CTE = "visible_answers AS ("
            + "SELECT a.post_id, a.author_user_id, a.created_at, a.is_teacher_validated, a.is_accepted "
            + "FROM post_answers a JOIN visible_posts p ON p.id = a.post_id "
            + "WHERE NOT a.is_deleted AND NOT a.is_hidden)";

    /** CTE for question posts and their first visible answer timestamp. */
    private static final String QUESTIONS_CTE = "questions AS ("
            + "SELECT p.id, p.created_at, "
            + "(SELECT min(a.created_at) FROM visible_answers a WHERE a.post_id = p.id) AS first_answer "
            + "FROM visible_posts p WHERE p.post_type = 'QUESTION')";

    /** Common subquery for counting visible posts. */
    private static final String POSTS_COUNT_SQL = "(SELECT count(*) FROM visible_posts)";

    /**
     * Common subquery for distinct participants across visible posts, answers, and comments.
     * Filtered by :since (e.g. 7 days for stats, or Instant.EPOCH for all-time summary).
     */
    private static final String PARTICIPANTS_COUNT_SQL = "(SELECT count(*) FROM ("
            + "SELECT author_user_id FROM visible_posts WHERE created_at >= :since "
            + "UNION SELECT author_user_id FROM visible_answers WHERE created_at >= :since "
            + "UNION SELECT c.author_user_id FROM post_comments c JOIN visible_posts p ON p.id = c.post_id "
            + "WHERE c.cohort_id = :cohort AND NOT c.is_deleted AND NOT c.is_hidden AND c.created_at >= :since"
            + ") participants)";

    /** Common subquery for visible questions without a visible answer. */
    private static final String UNANSWERED_COUNT_SQL = "(SELECT count(*) FROM questions WHERE first_answer IS NULL)";

    /** Common subquery for visible questions with a visible answer. */
    private static final String ANSWERED_COUNT_SQL = "(SELECT count(*) FROM questions WHERE first_answer IS NOT NULL)";

    /** Common subquery for the median seconds to the first visible answer. */
    private static final String MEDIAN_SECONDS_SQL = "(SELECT percentile_cont(0.5) WITHIN GROUP "
            + "(ORDER BY extract(epoch FROM first_answer - created_at)) "
            + "FROM questions WHERE first_answer IS NOT NULL)";

    /** Common subquery for visible questions with a visible accepted answer. */
    private static final String RESOLVED_COUNT_SQL = "(SELECT count(*) FROM questions q WHERE EXISTS "
            + "(SELECT 1 FROM visible_answers a WHERE a.post_id = q.id AND a.is_accepted))";

    /** Same participants subquery, over the window bound to :active_since instead of :since. */
    private static final String ACTIVE_PARTICIPANTS_COUNT_SQL = PARTICIPANTS_COUNT_SQL.replace(":since", ":active_since");

    /** Full stats statement for staff audit view. */
    private static final String ACTIVITY_SQL = WITH_CLAUSE + VISIBLE_POSTS_CTE + ", "
            + VISIBLE_ANSWERS_CTE + ", " + QUESTIONS_CTE + " "
            + "SELECT " + POSTS_COUNT_SQL + " AS posts, "
            + UNANSWERED_COUNT_SQL + " AS unanswered, "
            + ANSWERED_COUNT_SQL + " AS answered, "
            + MEDIAN_SECONDS_SQL + " AS median_seconds, "
            + "(SELECT count(*) FROM visible_answers WHERE is_teacher_validated) AS validated, "
            + "(SELECT count(*) FROM content_reports r WHERE r.cohort_id = :cohort AND r.status = 'PENDING') "
            + "AS open_reports, "
            + PARTICIPANTS_COUNT_SQL + " AS active_participants, "
            + RESOLVED_COUNT_SQL + " AS resolved";

    /** Public summary statement for members: no staff-only counters (validated answers, reports). */
    private static final String SUMMARY_SQL = WITH_CLAUSE + VISIBLE_POSTS_CTE + ", "
            + VISIBLE_ANSWERS_CTE + ", " + QUESTIONS_CTE + " "
            + "SELECT " + POSTS_COUNT_SQL + " AS posts, "
            + PARTICIPANTS_COUNT_SQL + " AS participants, "
            + UNANSWERED_COUNT_SQL + " AS unanswered, "
            + ANSWERED_COUNT_SQL + " AS answered, "
            + MEDIAN_SECONDS_SQL + " AS median_seconds, "
            + ACTIVE_PARTICIPANTS_COUNT_SQL + " AS active_participants";

    /** Participation statement: visible questions and answers authored by :user. */
    private static final String PARTICIPATION_SQL = WITH_CLAUSE + VISIBLE_POSTS_CTE + ", " + VISIBLE_ANSWERS_CTE + " "
            + "SELECT (SELECT count(*) FROM visible_posts WHERE post_type = 'QUESTION' "
            + "AND author_user_id = :user) AS questions, "
            + "(SELECT count(*) FROM visible_answers WHERE author_user_id = :user) AS answers, "
            + "(SELECT count(*) FROM visible_answers WHERE author_user_id = :user AND is_accepted) AS accepted, "
            + "(SELECT count(*) FROM visible_answers WHERE author_user_id = :user AND is_teacher_validated) "
            + "AS validated";

    /** CTE for cohorts belonging to the caller's organization. */
    private static final String ORG_COHORTS_CTE = "org_cohorts AS ("
            + "SELECT c.cohort_id FROM cohort_communities c WHERE c.organization_id = :org)";

    /** CTE for visible posts across the organization's cohorts. */
    private static final String ORG_VISIBLE_POSTS_CTE = "visible_posts AS ("
            + "SELECT p.id, p.cohort_id, p.post_type, p.created_at, p.author_user_id "
            + "FROM posts p JOIN org_cohorts oc ON oc.cohort_id = p.cohort_id "
            + "WHERE NOT p.is_deleted AND p.status <> 'HIDDEN')";

    /** CTE for visible answers joining visible posts across the organization. */
    private static final String ORG_VISIBLE_ANSWERS_CTE = "visible_answers AS ("
            + "SELECT a.id, a.post_id, p.cohort_id, a.author_user_id, a.created_at, a.is_teacher_validated "
            + "FROM post_answers a JOIN visible_posts p ON p.id = a.post_id "
            + "WHERE NOT a.is_deleted AND NOT a.is_hidden)";

    /** CTE for post IDs that have at least one visible answer across the organization. */
    private static final String ORG_ANSWERED_POST_IDS_CTE = "answered_post_ids AS ("
            + "SELECT DISTINCT a.post_id FROM visible_answers a)";

    /** CTE for question posts across the organization, resolved with whether they have an answer in linear time. */
    private static final String ORG_QUESTIONS_CTE = "questions AS ("
            + "SELECT p.id, (ans.post_id IS NOT NULL) AS is_answered "
            + "FROM visible_posts p "
            + "LEFT JOIN answered_post_ids ans ON ans.post_id = p.id "
            + "WHERE p.post_type = 'QUESTION')";

    /** CTE for distinct activity (post, answer, comment) across the organization within the active window. */
    private static final String ORG_RECENT_ACTIVITY_CTE = "recent_activity AS ("
            + "SELECT cohort_id, author_user_id FROM visible_posts WHERE created_at >= :since "
            + "UNION "
            + "SELECT cohort_id, author_user_id FROM visible_answers WHERE created_at >= :since "
            + "UNION "
            + "SELECT c.cohort_id, c.author_user_id FROM post_comments c "
            + "JOIN org_cohorts oc ON oc.cohort_id = c.cohort_id "
            + "JOIN visible_posts p ON p.id = c.post_id "
            + "WHERE NOT c.is_deleted AND NOT c.is_hidden AND c.created_at >= :since)";

    /** Full global stats statement for platform staff dashboard. */
    private static final String GLOBAL_ACTIVITY_SQL = WITH_CLAUSE + ORG_COHORTS_CTE + ", "
            + ORG_VISIBLE_POSTS_CTE + ", " + ORG_VISIBLE_ANSWERS_CTE + ", "
            + ORG_ANSWERED_POST_IDS_CTE + ", " + ORG_QUESTIONS_CTE + ", "
            + ORG_RECENT_ACTIVITY_CTE + " "
            + "SELECT (SELECT count(*) FROM visible_posts) AS posts, "
            + "(SELECT count(*) FROM questions) AS questions, "
            + "(SELECT count(*) FROM questions WHERE NOT is_answered) AS questions_unanswered, "
            + "(SELECT count(*) FROM visible_answers) AS answers, "
            + "(SELECT count(*) FROM visible_answers WHERE is_teacher_validated) AS answers_validated_by_teacher, "
            + "(SELECT count(*) FROM content_reports r JOIN org_cohorts oc ON oc.cohort_id = r.cohort_id "
            + "WHERE r.status = 'PENDING') AS open_reports, "
            + "(SELECT count(DISTINCT author_user_id) FROM recent_activity) AS active_participants, "
            + "(SELECT count(DISTINCT cohort_id) FROM recent_activity) AS active_cohorts";

    /** JDBC template with named parameters. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Constructs the repository.
     *
     * @param template JDBC template with named parameters
     */
    public CohortStatsRepository(final NamedParameterJdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Computes the counters of one cohort community.
     *
     * @param cohortId cohort to measure
     * @param activeSince start of the window that defines an active participant
     * @return the counters
     */
    public CohortActivity activity(final UUID cohortId, final Instant activeSince) {
        final MapSqlParameterSource params = new MapSqlParameterSource(
                Map.of("cohort", cohortId, "since", Timestamp.from(activeSince)));
        return jdbc.queryForObject(ACTIVITY_SQL, params, (rs, row) -> {
            final BigDecimal median = rs.getBigDecimal("median_seconds");
            return new CohortActivity(rs.getLong("posts"), rs.getLong("unanswered"), rs.getLong("answered"),
                    median == null ? null : median.doubleValue(), rs.getLong("validated"),
                    rs.getLong("open_reports"), rs.getLong("active_participants"),
                    rs.getLong("resolved"));
        });
    }

    /**
     * Computes the public summary counters of one cohort community. Reuses the visibility rules and
     * subqueries of {@link #activity}; participants are all-time (since epoch) and active participants
     * use the given window. It never reads reports or the teacher seal.
     *
     * @param cohortId cohort to measure
     * @param activeSince start of the window that defines an active participant
     * @return the summary counters
     */
    public CohortSummaryData summary(final UUID cohortId, final Instant activeSince) {
        final MapSqlParameterSource params = new MapSqlParameterSource(
                Map.of("cohort", cohortId, "since", Timestamp.from(Instant.EPOCH),
                        "active_since", Timestamp.from(activeSince)));
        return jdbc.queryForObject(SUMMARY_SQL, params, (rs, row) -> {
            final BigDecimal median = rs.getBigDecimal("median_seconds");
            return new CohortSummaryData(rs.getLong("posts"), rs.getLong("participants"),
                    rs.getLong("unanswered"), rs.getLong("answered"),
                    median == null ? null : median.doubleValue(), rs.getLong("active_participants"));
        });
    }

    /**
     * Counts the visible content authored by one user in one cohort. Reuses the visibility CTEs, so hidden or
     * deleted content and content of other cohorts never counts.
     *
     * @param cohortId cohort to measure
     * @param userId author to count
     * @return the counters, zeros when the user has no visible content
     */
    public UserParticipation participation(final UUID cohortId, final UUID userId) {
        final MapSqlParameterSource params = new MapSqlParameterSource(
                Map.of("cohort", cohortId, "user", userId));
        return jdbc.queryForObject(PARTICIPATION_SQL, params, (rs, row) -> new UserParticipation(
                rs.getLong("questions"), rs.getLong("answers"), rs.getLong("accepted"), rs.getLong("validated")));
    }

    /**
     * Computes the global activity counters across all cohorts of an organization.
     *
     * @param organizationId organization to measure
     * @param activeSince start of the window that defines active participants and active cohorts
     * @return the global activity counters
     */
    public GlobalActivity globalActivity(final UUID organizationId, final Instant activeSince) {
        final MapSqlParameterSource params = new MapSqlParameterSource(
                Map.of("org", organizationId, "since", Timestamp.from(activeSince)));
        return jdbc.queryForObject(GLOBAL_ACTIVITY_SQL, params, (rs, row) -> new GlobalActivity(
                rs.getLong("posts"),
                rs.getLong("questions"),
                rs.getLong("questions_unanswered"),
                rs.getLong("answers"),
                rs.getLong("answers_validated_by_teacher"),
                rs.getLong("open_reports"),
                rs.getLong("active_participants"),
                rs.getLong("active_cohorts")));
    }
}
