package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorFailedRunsPort;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * Reads the failed runs of an attempt from the client stream of the evidence store. The query needs
 * PostgreSQL {@code jsonb}; where the store does not exist (the dev profile on H2) the count is zero and
 * the hint step unlocks by time alone.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public final class JdbcTutorFailedRuns implements TutorFailedRunsPort {

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the reader.
     * @param assessmentJdbcTemplate JDBC operations of the application datasource
     */
    public JdbcTutorFailedRuns(JdbcTemplate assessmentJdbcTemplate) {
        this.jdbcTemplate = assessmentJdbcTemplate;
    }

    @Override
    public int failedRunsSince(String attemptId, Instant since) {
        try {
            Integer failed = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                      FROM assessment_events e
                      JOIN assessment_sessions s ON s.session_id = e.session_id
                     WHERE s.attempt_id = ? AND e.stream = 'CLIENT' AND e.event_type = 'RUN_FINISHED'
                       AND e.server_ts >= ?
                       AND jsonb_typeof(e.payload -> 'exitCode') = 'number'
                       AND (e.payload ->> 'exitCode')::int <> 0
                    """, Integer.class, attemptId, Timestamp.from(since));
            return failed == null ? 0 : failed;
        } catch (DataAccessException unavailable) {
            log.debug("Failed runs of attempt {} could not be read: {}", attemptId,
                    unavailable.getClass().getSimpleName());
            return 0;
        }
    }
}
