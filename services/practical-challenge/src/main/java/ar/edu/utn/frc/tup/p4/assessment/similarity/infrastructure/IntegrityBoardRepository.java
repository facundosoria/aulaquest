package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The attempts of a challenge in a course with the highest similarity each one has, for the integrity board.
 * Pairs only count when the other attempt belongs to the same organization and cohort and to another student.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class IntegrityBoardRepository {

    /**
     * The highest similarity of attempt {@code a}, as {@code best}: pairs only count with another student's attempt
     * of the same organization and cohort. Its only parameter is the algorithm version.
     */
    private static final String BEST_PAIR = """
              LEFT JOIN LATERAL (
                   SELECT p.score, o.attempt_id AS other_attempt_id, o.student_id AS other_student_id
                     FROM attempt_similarity_pairs p
                     JOIN attempts o ON o.attempt_id = CASE WHEN p.attempt_a_id = a.attempt_id
                                                            THEN p.attempt_b_id ELSE p.attempt_a_id END
                    WHERE (p.attempt_a_id = a.attempt_id OR p.attempt_b_id = a.attempt_id)
                      AND p.algorithm_version = ? AND p.organization_id = a.organization_id
                      AND o.organization_id = a.organization_id AND o.course_cohort_id = a.course_cohort_id
                      AND (a.student_id IS NULL OR o.student_id IS NULL OR o.student_id <> a.student_id)
                    ORDER BY p.score DESC, o.attempt_id
                    LIMIT 1) best ON TRUE
            """;

    /**
     * The challenge an attempt counts for in the course figures, the same one the attempt summary groups by: the
     * Motor challenge of its row, or the row itself when it has none.
     */
    private static final String CHALLENGE = "COALESCE(pc.challenge_id, pc.practical_challenge_id)";

    /**
     * Submitted attempts of a course per challenge whose highest similarity reaches a threshold. Parameters: the
     * algorithm version, the course and the threshold.
     */
    private static final String ALERTS_BY_CHALLENGE = "SELECT " + CHALLENGE + " AS challenge_id, count(*) AS total"
            + " FROM attempts a"
            + " JOIN practical_challenges pc ON pc.practical_challenge_id = a.practical_challenge_id\n"
            + BEST_PAIR
            + " WHERE a.course_cohort_id = ? AND a.submission_datetime IS NOT NULL AND best.score >= ?";

    /** The attempt, its highest similarity and the state of its comparison job. */
    private static final String SELECT = """
            SELECT a.attempt_id, a.student_id, a.submission_datetime IS NOT NULL AS submitted,
                   a.attempt_ordinal, a.submission_datetime AS submitted_at,
                   best.score AS max_similarity, best.other_attempt_id AS most_similar_attempt_id,
                   best.other_student_id AS most_similar_student_id,
                   (SELECT j.status FROM attempt_similarity_jobs j WHERE j.attempt_id = a.attempt_id) AS job_status,
                   c.status AS correction_status, c.quality AS correction_quality
              FROM attempts a
            """ + BEST_PAIR + """
              LEFT JOIN LATERAL (
                   SELECT ec.status, ec.quality FROM engine_corrections ec WHERE ec.attempt_id = a.attempt_id
                    ORDER BY ec.creation_datetime DESC LIMIT 1) c ON TRUE
             WHERE a.course_cohort_id = ? AND (a.practical_challenge_id = ? OR a.drawn_from_challenge_id = ?)
               AND a.attempt_id > ?
            """;

    /** Organization filter, appended when the caller organization is enforced. */
    private static final String BY_ORGANIZATION = " AND a.organization_id = ?";

    /** Keeps the attempts whose student or attempt id contains a text; two parameters, the same pattern. */
    private static final String BY_SEARCH =
            " AND (a.student_id ILIKE ? ESCAPE '\\' OR a.attempt_id ILIKE ? ESCAPE '\\')";

    /** Stable page order. */
    private static final String ORDER = " ORDER BY a.attempt_id LIMIT ?";

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param jdbcTemplate shared datasource
     */
    public IntegrityBoardRepository(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * An attempt of the board.
     *
     * @param attemptId the attempt
     * @param studentId the student
     * @param submitted whether it was delivered
     * @param maxSimilarity highest similarity, or null
     * @param jobStatus state of the comparison job, or null when never registered
     * @param attemptOrdinal ordinal of the attempt among the attempts of its student, or null
     * @param submittedAt when the attempt was delivered, or null
     * @param correctionStatus status of its latest correction, or null when it has none
     * @param quality quality of its latest correction, or null
     * @param mostSimilarAttemptId the attempt it resembles most, or null when none
     * @param mostSimilarStudentId the student of that attempt, or null
     */
    public record BoardAttempt(String attemptId, String studentId, boolean submitted, Double maxSimilarity,
            String jobStatus, Integer attemptOrdinal, Instant submittedAt, String correctionStatus,
            BigDecimal quality, String mostSimilarAttemptId, String mostSimilarStudentId) {

        /**
         * An attempt without the facts of the review queue.
         * @param attempt the attempt
         * @param student the student
         * @param delivered whether it was delivered
         * @param similarity highest similarity, or null
         * @param job state of the comparison job, or null
         */
        public BoardAttempt(String attempt, String student, boolean delivered, Double similarity,
                String job) {
            this(attempt, student, delivered, similarity, job, null, null, null, null, null, null);
        }
    }

    /**
     * Reads one page of attempts, after a cursor.
     * @param courseId the course cohort
     * @param challengeId the challenge, by variant row or by the challenge it was drawn from
     * @param organizationId the organization to enforce, or null when it is not enforced
     * @param afterAttemptId the last attempt of the previous page, or an empty text
     * @param algorithmVersion algorithm version of the similarity to read
     * @param limit rows to read
     * @return the attempts in id order
     */
    public List<BoardAttempt> findAttempts(String courseId, String challengeId, UUID organizationId,
            String afterAttemptId, String algorithmVersion, int limit) {
        return findAttempts(courseId, challengeId, organizationId, afterAttemptId, algorithmVersion, limit, null);
    }

    /**
     * Reads one page of attempts, after a cursor, keeping only the ones whose student or attempt id contains a
     * text. The cursor and the order by attempt id do not change.
     * @param courseId the course cohort
     * @param challengeId the challenge, by variant row or by the challenge it was drawn from
     * @param organizationId the organization to enforce, or null when it is not enforced
     * @param afterAttemptId the last attempt of the previous page, or an empty text
     * @param algorithmVersion algorithm version of the similarity to read
     * @param limit rows to read
     * @param search text to look for, or null for every attempt
     * @return the attempts in id order
     */
    public List<BoardAttempt> findAttempts(String courseId, String challengeId, UUID organizationId,
            String afterAttemptId, String algorithmVersion, int limit, String search) {
        org.springframework.jdbc.core.RowMapper<BoardAttempt> mapper = (row, number) -> new BoardAttempt(
                row.getString("attempt_id"), row.getString("student_id"), row.getBoolean("submitted"),
                row.getObject("max_similarity") == null ? null : row.getDouble("max_similarity"),
                row.getString("job_status"),
                row.getObject("attempt_ordinal") == null ? null : row.getInt("attempt_ordinal"),
                row.getTimestamp("submitted_at") == null ? null : row.getTimestamp("submitted_at").toInstant(),
                row.getString("correction_status"), row.getBigDecimal("correction_quality"),
                row.getString("most_similar_attempt_id"), row.getString("most_similar_student_id"));
        List<Object> arguments = new ArrayList<>(List.of(algorithmVersion, courseId, challengeId, challengeId,
                afterAttemptId));
        StringBuilder sql = new StringBuilder(SELECT);
        if (organizationId != null) {
            sql.append(BY_ORGANIZATION);
            arguments.add(organizationId);
        }
        if (search != null) {
            sql.append(BY_SEARCH);
            String pattern = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            arguments.add(pattern);
            arguments.add(pattern);
        }
        arguments.add(limit);
        return jdbc.query(sql.append(ORDER).toString(), mapper, arguments.toArray());
    }

    /**
     * How many submitted attempts of one challenge reach the alert threshold.
     *
     * @param challengeId the challenge it counts for in the course figures
     * @param total the attempts
     */
    public record ChallengeAlerts(String challengeId, long total) {
    }

    /**
     * Counts, per challenge, the submitted attempts of a course whose highest similarity reaches a threshold.
     * @param courseId the course cohort
     * @param organizationId the organization to enforce, or null when it is not enforced
     * @param algorithmVersion algorithm version of the similarity to read
     * @param threshold the lowest similarity that is an alert
     * @return one row per challenge with alerts
     */
    public List<ChallengeAlerts> countAlertsByChallenge(String courseId, UUID organizationId, String algorithmVersion,
            double threshold) {
        String sql = ALERTS_BY_CHALLENGE + (organizationId == null ? "" : BY_ORGANIZATION) + " GROUP BY " + CHALLENGE;
        org.springframework.jdbc.core.RowMapper<ChallengeAlerts> mapper = (row, number) ->
                new ChallengeAlerts(row.getString("challenge_id"), row.getLong("total"));
        return organizationId == null
                ? jdbc.query(sql, mapper, algorithmVersion, courseId, threshold)
                : jdbc.query(sql, mapper, algorithmVersion, courseId, threshold, organizationId);
    }
}
