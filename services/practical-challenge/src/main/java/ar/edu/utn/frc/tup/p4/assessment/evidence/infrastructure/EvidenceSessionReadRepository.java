package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Read-only access to the assessment sessions of an attempt, for the summary and
 * the DEVICE_CHANGED flag (TML-017). Sessions are read by attempt, newest last.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class EvidenceSessionReadRepository {

    /** Maps a session row to the read model. */
    private static final RowMapper<StoredSession> MAPPER = (row, rowNumber) -> new StoredSession(
            row.getObject("session_id", UUID.class),
            row.getString("state"),
            row.getTimestamp("created_at").toInstant(),
            row.getTimestamp("ended_at") == null ? null : row.getTimestamp("ended_at").toInstant(),
            row.getObject("install_id", UUID.class),
            row.getObject("previous_session_id", UUID.class),
            row.getString("stack_snapshot"));

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the session read repository.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public EvidenceSessionReadRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbcTemplate = evidenceJdbcTemplate;
    }

    /**
     * Reads the sessions of an attempt in creation order.
     * @param attemptId the attempt
     * @return the sessions
     */
    public List<StoredSession> findByAttempt(String attemptId) {
        return jdbcTemplate.query("""
                SELECT session_id, state, created_at, ended_at, install_id, previous_session_id, stack_snapshot
                  FROM assessment_sessions
                 WHERE attempt_id = ?
                 ORDER BY created_at
                """, MAPPER, attemptId);
    }

    /**
     * Tells whether an attempt has at least one assessment session. The environment
     * mode itself is resolved by the mode port (SES-017); this is only a hint of
     * "there is evidence to read".
     * @param attemptId the attempt
     * @return true when the attempt has a session
     */
    public boolean hasSessions(String attemptId) {
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM assessment_sessions WHERE attempt_id = ?", Integer.class, attemptId);
        return total != null && total > 0;
    }

    /**
     * A stored assessment session, as read for the summary.
     *
     * @param sessionId the session
     * @param state the session state
     * @param createdAt when the session was created
     * @param endedAt when it ended, or null
     * @param installId the installation identifier
     * @param previousSessionId the session it superseded, or null
     * @param stackSnapshot canonical CON-400 stack JSON stored at pairing, or null for old sessions
     */
    public record StoredSession(UUID sessionId, String state, java.time.Instant createdAt,
            java.time.Instant endedAt, UUID installId, UUID previousSessionId, String stackSnapshot) {
    }
}
