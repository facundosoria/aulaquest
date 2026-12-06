package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the stored similarity for the teacher panels. Every query starts from one attempt and only reaches
 * attempts of the same organization and the same course cohort, with the organization compared inside the SQL, so a
 * teacher of the course never sees an attempt of another course or organization.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class SimilarityQueryRepository {

    /** Pairs of an attempt with the other attempt, limited to its organization and cohort and to another student. */
    static final String PAIRS = """
            SELECT p.attempt_a_id, p.score, p.computed_at, p.matched_fragments::text AS fragments,
                   o.attempt_id AS other_attempt_id, o.student_id AS other_student_id,
                   o.attempt_ordinal AS other_attempt_ordinal, o.submission_datetime AS other_submitted_at
              FROM attempts me
              JOIN attempt_similarity_pairs p ON p.organization_id = me.organization_id
               AND p.algorithm_version = ?
               AND (p.attempt_a_id = me.attempt_id OR p.attempt_b_id = me.attempt_id)
              JOIN attempts o ON o.attempt_id = CASE WHEN p.attempt_a_id = me.attempt_id
                                                     THEN p.attempt_b_id ELSE p.attempt_a_id END
               AND o.organization_id = me.organization_id AND o.course_cohort_id = me.course_cohort_id
               AND (me.student_id IS NULL OR o.student_id IS NULL OR o.student_id <> me.student_id)
             WHERE me.attempt_id = ? AND me.organization_id IS NOT NULL AND me.course_cohort_id IS NOT NULL
             ORDER BY p.score DESC, o.attempt_id
            """;

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param jdbcTemplate shared datasource
     */
    public SimilarityQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * A stored pair seen from one attempt.
     *
     * @param otherAttemptId the other attempt
     * @param otherStudentId the other student
     * @param score similarity
     * @param computedAt when it was computed
     * @param fragmentsJson matched fragments, written from the side of the smaller attempt id
     * @param requestedIsFirst whether the attempt read is the first side of the stored fragments
     * @param otherAttemptOrdinal ordinal of the other attempt among the attempts of its student, or null
     * @param otherSubmittedAt when the other attempt was delivered, or null
     */
    public record StoredPair(String otherAttemptId, String otherStudentId, double score, Instant computedAt,
            String fragmentsJson, boolean requestedIsFirst, Integer otherAttemptOrdinal, Instant otherSubmittedAt) {

        /**
         * A pair without the facts of the other attempt.
         * @param otherAttempt the other attempt
         * @param otherStudent the other student
         * @param similarity similarity
         * @param computed when it was computed
         * @param fragments matched fragments
         * @param firstSide whether the attempt read is the first side
         */
        public StoredPair(String otherAttempt, String otherStudent, double similarity, Instant computed,
                String fragments, boolean firstSide) {
            this(otherAttempt, otherStudent, similarity, computed, fragments, firstSide, null, null);
        }
    }

    /**
     * Reads the pairs of an attempt.
     * @param attemptId the attempt read
     * @param algorithmVersion algorithm version to read
     * @return the pairs, highest score first
     */
    public List<StoredPair> findPairs(String attemptId, String algorithmVersion) {
        return jdbc.query(PAIRS, (row, number) -> new StoredPair(row.getString("other_attempt_id"),
                row.getString("other_student_id"), row.getDouble("score"), row.getTimestamp("computed_at").toInstant(),
                row.getString("fragments"), attemptId.equals(row.getString("attempt_a_id")),
                row.getObject("other_attempt_ordinal") == null ? null : row.getInt("other_attempt_ordinal"),
                row.getTimestamp("other_submitted_at") == null ? null
                        : row.getTimestamp("other_submitted_at").toInstant()),
                algorithmVersion, attemptId);
    }

    /**
     * Reads the state of the comparison job of an attempt.
     * @param attemptId the attempt
     * @param organizationId the organization of the attempt
     * @return the job status, empty when the attempt was never registered
     */
    public Optional<String> findJobStatus(String attemptId, UUID organizationId) {
        return jdbc.query("SELECT status FROM attempt_similarity_jobs WHERE attempt_id = ? AND organization_id = ?",
                (row, number) -> row.getString("status"), attemptId, organizationId).stream().findFirst();
    }

    /**
     * The organization of an attempt, read from its persisted row.
     * @param attemptId the attempt
     * @return the organization, empty when the attempt has none
     */
    public Optional<UUID> findOrganization(String attemptId) {
        return jdbc.query("SELECT organization_id FROM attempts WHERE attempt_id = ? AND organization_id IS NOT NULL",
                (row, number) -> row.getObject("organization_id", UUID.class), attemptId).stream().findFirst();
    }
}
