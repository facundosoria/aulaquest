package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ChainLink;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SessionWatch;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.StoredLink;

/**
 * Read-only PostgreSQL view of the session (V13/V14) and evidence tables for the gap module. It
 * issues SELECT statements only.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class JdbcGapSourceAdapter implements GapSourcePort {

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the adapter.
     *
     * @param gapJdbcTemplate shared datasource JDBC operations
     */
    public JdbcGapSourceAdapter(JdbcTemplate gapJdbcTemplate) {
        this.jdbcTemplate = gapJdbcTemplate;
    }

    /** {@inheritDoc} */
    @Override
    public List<SessionWatch> activeSessions() {
        return jdbcTemplate.query("""
                SELECT session_id, last_signal_at, last_client_seq
                FROM assessment_sessions
                WHERE state = 'ACTIVE'
                """, (row, rowNumber) -> {
                    Timestamp lastSignal = row.getTimestamp("last_signal_at");
                    return new SessionWatch(row.getObject("session_id", UUID.class),
                            lastSignal == null ? null : lastSignal.toInstant(), row.getLong("last_client_seq"));
                });
    }

    /** {@inheritDoc} */
    @Override
    public List<Long> clientSeqs(UUID sessionId) {
        return jdbcTemplate.queryForList("""
                SELECT seq FROM assessment_events
                WHERE session_id = ? AND stream = 'CLIENT'
                ORDER BY seq
                """, Long.class, sessionId);
    }

    /** {@inheritDoc} */
    @Override
    public Optional<ChainLink> clientEventLink(UUID sessionId, long seq) {
        return jdbcTemplate.query("""
                SELECT prev_hash, event_hash FROM assessment_events
                WHERE session_id = ? AND stream = 'CLIENT' AND seq = ?
                """, (row, rowNumber) -> new ChainLink(row.getString("prev_hash").trim(),
                        row.getString("event_hash").trim()), sessionId, seq).stream().findFirst();
    }

    /** {@inheritDoc} */
    @Override
    public List<StoredLink> clientLinks(UUID sessionId, SeqRange range) {
        return jdbcTemplate.query("""
                SELECT seq, prev_hash, event_hash FROM assessment_events
                WHERE session_id = ? AND stream = 'CLIENT' AND seq BETWEEN ? AND ?
                ORDER BY seq
                """, (row, rowNumber) -> new StoredLink(row.getLong("seq"), row.getString("prev_hash").trim(),
                        row.getString("event_hash").trim()), sessionId, range.from(), range.to());
    }
}
