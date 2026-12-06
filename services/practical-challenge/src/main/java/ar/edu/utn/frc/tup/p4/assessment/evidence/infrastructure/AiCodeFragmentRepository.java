package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AiFragment;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores the fingerprints of the code the AI returned, one row per source event and fingerprint ({@code V184}). */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AiCodeFragmentRepository {

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public AiCodeFragmentRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbc = evidenceJdbcTemplate;
    }

    /**
     * Reads the organization of an attempt, the one every row of the attempt carries.
     * @param attemptId the attempt
     * @return its organization, or empty when the attempt is not stored
     */
    public Optional<UUID> organizationOf(String attemptId) {
        return jdbc.query("SELECT organization_id FROM attempts WHERE attempt_id = ?",
                (row, rowNumber) -> row.getObject("organization_id", UUID.class), attemptId).stream()
                .filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Stores the fragments that are not stored yet; a fragment already stored is left as it is.
     * @param attemptId the attempt
     * @param organizationId the organization of the attempt
     * @param fragments the fragments to store
     * @param now when the rows are created
     */
    public void insertMissing(String attemptId, UUID organizationId, List<AiFragment> fragments, Instant now) {
        jdbc.batchUpdate("""
                INSERT INTO ai_code_fragments (fragment_id, attempt_id, organization_id, session_id, source_event_id,
                    source_type, fingerprint, normalized_fingerprint, line_count, observed_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (source_event_id, fingerprint) DO NOTHING
                """, fragments, fragments.size(), (statement, fragment) -> {
                    int column = 0;
                    statement.setObject(++column, UUID.randomUUID());
                    statement.setString(++column, attemptId);
                    statement.setObject(++column, organizationId);
                    statement.setObject(++column, fragment.sessionId());
                    statement.setObject(++column, fragment.sourceEventId());
                    statement.setString(++column, fragment.sourceType());
                    statement.setString(++column, fragment.fingerprint());
                    statement.setString(++column, fragment.normalizedFingerprint());
                    statement.setInt(++column, fragment.lines());
                    statement.setTimestamp(++column, Timestamp.from(fragment.observedAt()));
                    statement.setTimestamp(++column, Timestamp.from(now));
                });
    }

    /**
     * Reads the stored fragments of an attempt.
     * @param attemptId the attempt
     * @return the fragments, oldest first
     */
    public List<AiFragment> findByAttempt(String attemptId) {
        return jdbc.query("""
                SELECT session_id, source_event_id, source_type, fingerprint, normalized_fingerprint, line_count,
                       observed_at
                  FROM ai_code_fragments WHERE attempt_id = ? ORDER BY observed_at, source_event_id, fingerprint
                """, (row, rowNumber) -> new AiFragment(row.getObject("session_id", UUID.class),
                row.getObject("source_event_id", UUID.class), row.getString("source_type"),
                row.getString("fingerprint"), row.getString("normalized_fingerprint"), row.getInt("line_count"),
                row.getTimestamp("observed_at").toInstant()), attemptId);
    }
}
