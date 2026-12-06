package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Reads what two students of the same challenge and course share. Every query starts from one attempt and
 * only reaches attempts of the same organization, the same challenge variant and the same course cohort, with the
 * organization compared inside the SQL, because {@code assessment_events} carries no organization of its own.
 * A teacher of the course may therefore see the result: no attempt of another course or organization can appear.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class CrossStudentReadRepository {

    /**
     * Pastes of an attempt, outside text only, whose text another student of the course pasted too. The columns
     * after the joins pin every attempt of the pair to one organization, challenge and cohort.
     */
    static final String SHARED_PASTES = """
            SELECT p.event_id AS own_event_id, p.payload ->> 'textHash' AS text_hash,
                   CASE WHEN jsonb_typeof(p.payload -> 'originalBytes') = 'number'
                        THEN (p.payload ->> 'originalBytes')::bigint END AS chars,
                   other.attempt_id AS other_attempt_id
              FROM attempts a
              JOIN assessment_sessions s ON s.attempt_id = a.attempt_id
              JOIN assessment_events p ON p.session_id = s.session_id
               AND p.stream = 'CLIENT' AND p.event_type = 'EDITOR_PASTE'
              JOIN assessment_events q ON q.event_type = 'EDITOR_PASTE' AND q.stream = 'CLIENT'
               AND (q.payload ->> 'textHash') = (p.payload ->> 'textHash')
              JOIN assessment_sessions s2 ON s2.session_id = q.session_id
              JOIN attempts other ON other.attempt_id = s2.attempt_id
               AND other.attempt_id <> a.attempt_id
               AND other.organization_id = a.organization_id
               AND other.practical_challenge_id = a.practical_challenge_id
               AND other.course_cohort_id = a.course_cohort_id
             WHERE a.attempt_id = ?
               AND a.organization_id IS NOT NULL AND a.course_cohort_id IS NOT NULL
               AND (p.payload ->> 'textHash') IS NOT NULL
               AND (p.payload ->> 'erased') IS NULL AND (q.payload ->> 'erased') IS NULL
               AND CASE WHEN jsonb_typeof(p.payload -> 'originalBytes') = 'number'
                        THEN (p.payload ->> 'originalBytes')::bigint END >= ?
               AND NOT EXISTS (SELECT 1 FROM assessment_events c
                                 JOIN assessment_sessions cs ON cs.session_id = c.session_id
                                WHERE cs.attempt_id = a.attempt_id AND c.event_type = 'EDITOR_COPY'
                                  AND (c.payload ->> 'textHash') = (p.payload ->> 'textHash'))
               AND NOT EXISTS (SELECT 1 FROM assessment_events c
                                 JOIN assessment_sessions cs ON cs.session_id = c.session_id
                                WHERE cs.attempt_id = other.attempt_id AND c.event_type = 'EDITOR_COPY'
                                  AND (c.payload ->> 'textHash') = (q.payload ->> 'textHash'))
             ORDER BY p.server_ts, p.event_id, other.attempt_id
            """;

    /**
     * Questions of an attempt to the AI whose normalized text another student of the course asked too. The expression
     * is the one {@code V186} indexes.
     */
    static final String SHARED_PROMPTS = """
            SELECT p.event_id AS own_event_id, other.attempt_id AS other_attempt_id
              FROM attempts a
              JOIN assessment_sessions s ON s.attempt_id = a.attempt_id
              JOIN assessment_events p ON p.session_id = s.session_id
               AND p.stream = 'SERVER' AND p.event_type = 'AI_REQUEST'
              JOIN assessment_events q ON q.event_type = 'AI_REQUEST' AND q.stream = 'SERVER'
               AND md5(lower(regexp_replace(trim(q.payload ->> 'message'), '\\s+', ' ', 'g')))
                 = md5(lower(regexp_replace(trim(p.payload ->> 'message'), '\\s+', ' ', 'g')))
              JOIN assessment_sessions s2 ON s2.session_id = q.session_id
              JOIN attempts other ON other.attempt_id = s2.attempt_id
               AND other.attempt_id <> a.attempt_id
               AND other.organization_id = a.organization_id
               AND other.practical_challenge_id = a.practical_challenge_id
               AND other.course_cohort_id = a.course_cohort_id
               AND other.student_id <> a.student_id
             WHERE a.attempt_id = ?
               AND a.organization_id IS NOT NULL AND a.course_cohort_id IS NOT NULL
               AND (p.payload ->> 'erased') IS NULL AND (q.payload ->> 'erased') IS NULL
               AND length(p.payload ->> 'message') >= ?
             ORDER BY p.server_ts, p.event_id, other.attempt_id
            """;

    /** Other students of the course whose sessions used the same device key. */
    static final String SHARED_DEVICES = """
            SELECT DISTINCT other.attempt_id AS other_attempt_id
              FROM attempts a
              JOIN assessment_sessions s ON s.attempt_id = a.attempt_id
              JOIN assessment_sessions s2 ON s2.device_key_id = s.device_key_id AND s2.attempt_id <> s.attempt_id
              JOIN attempts other ON other.attempt_id = s2.attempt_id
               AND other.organization_id = a.organization_id
               AND other.practical_challenge_id = a.practical_challenge_id
               AND other.course_cohort_id = a.course_cohort_id
               AND other.student_id <> a.student_id
             WHERE a.attempt_id = ?
               AND a.organization_id IS NOT NULL AND a.course_cohort_id IS NOT NULL
             ORDER BY other.attempt_id
            """;

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the repository.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public CrossStudentReadRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbcTemplate = evidenceJdbcTemplate;
    }

    /**
     * A question of the attempt that another student of the course asked too.
     *
     * @param eventId the request of the attempt
     * @param otherAttemptId the attempt of the other student
     */
    public record SharedPrompt(UUID eventId, String otherAttemptId) {
    }

    /**
     * Finds the questions of an attempt that another student of the course asked as well.
     * @param attemptId the attempt
     * @param minChars shortest question compared
     * @return one row per question and other attempt, in timeline order
     */
    public List<SharedPrompt> findSharedPrompts(String attemptId, int minChars) {
        return jdbcTemplate.query(SHARED_PROMPTS, (row, rowNumber) -> new SharedPrompt(
                row.getObject("own_event_id", UUID.class), row.getString("other_attempt_id")), attemptId, minChars);
    }

    /**
     * A paste of the attempt whose text another student of the course pasted too.
     *
     * @param eventId the paste of the attempt
     * @param textHash hash of the pasted text
     * @param chars size of the paste, in characters
     * @param otherAttemptId the attempt of the other student
     */
    public record SharedPaste(UUID eventId, String textHash, long chars, String otherAttemptId) {
    }

    /**
     * Finds the outside pastes of an attempt that another student of the course pasted as well. Deleted
     * payloads carry no hash and never match, and a paste below the minimum is left out.
     * @param attemptId the attempt
     * @param minChars smallest paste compared
     * @return one row per paste and other attempt, in timeline order
     */
    public List<SharedPaste> findSharedPastes(String attemptId, int minChars) {
        return jdbcTemplate.query(SHARED_PASTES, (row, rowNumber) -> new SharedPaste(
                row.getObject("own_event_id", UUID.class), row.getString("text_hash"), row.getLong("chars"),
                row.getString("other_attempt_id")), attemptId, minChars);
    }

    /**
     * Finds the other students of the course who used the same device key as the attempt.
     * @param attemptId the attempt
     * @return the attempts of those students, in id order
     */
    public List<String> findSharedDeviceAttempts(String attemptId) {
        return jdbcTemplate.query(SHARED_DEVICES, (row, rowNumber) -> row.getString("other_attempt_id"),
                attemptId);
    }
}
