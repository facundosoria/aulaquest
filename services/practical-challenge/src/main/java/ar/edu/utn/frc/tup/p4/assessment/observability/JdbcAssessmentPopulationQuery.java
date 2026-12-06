package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * One MVCC statement for sessions and all dispatch flags in PostgreSQL 16.
 */
@Repository
public class JdbcAssessmentPopulationQuery implements AssessmentPopulationQuery {
    /** Converts the duration precision to the exported seconds unit. */
    private static final double MILLIS_PER_SECOND = 1000.0;
    /** Existing application datasource. */
    private final JdbcTemplate jdbc;

    /** Creates the read-only aggregate adapter.
     * @param template shared JDBC access
     */
    public JdbcAssessmentPopulationQuery(JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Reads all counts in one database statement. Overrides must retain a single
     * consistent snapshot and must not move database access into gauge callbacks.
     * @param now instant used to compute dispatch age
     * @param silentBefore shared heartbeat cutoff
     * @param overdueBefore diagnostic dispatch-age cutoff
     * @return complete aggregate with its collection time
     */
    @Override
    public AssessmentPopulationSnapshot read(Instant now, Instant silentBefore, Instant overdueBefore) {
        return jdbc.queryForObject("""
                SELECT s.active, s.online, s.silent, d.pending, d.invalid_metadata, d.overdue, d.oldest
                FROM (
                    SELECT COUNT(*) FILTER (WHERE state = 'ACTIVE') AS active,
                           COUNT(*) FILTER (WHERE state = 'ACTIVE' AND liveness = 'ONLINE') AS online,
                           COUNT(*) FILTER (WHERE state = 'ACTIVE'
                               AND COALESCE(last_signal_at, created_at) < ?) AS silent
                    FROM assessment_sessions
                ) s CROSS JOIN (
                    SELECT COUNT(*) AS pending,
                           COUNT(*) FILTER (WHERE NOT valid) AS invalid_metadata,
                           COUNT(*) FILTER (WHERE valid AND frozen_at < ?) AS overdue,
                           MIN(CASE WHEN valid THEN frozen_at END) AS oldest
                    FROM (
                        SELECT COALESCE(frozen_recorded_at, submission_datetime) AS frozen_at,
                               (submitted_sha IS NOT NULL
                                AND REGEXP_LIKE(submitted_sha, '^[0-9a-fA-F]{40}$')
                                AND submission_datetime IS NOT NULL AND submission_datetime <= ?) AS valid
                        FROM attempts WHERE dispatch_pending = true
                    ) metadata
                ) d
                """, (row, number) -> {
                    long pending = row.getLong("pending");
                    Timestamp oldest = row.getTimestamp("oldest");
                    double age = pending == 0 ? 0 : oldest == null ? Double.NaN
                            : Duration.between(oldest.toInstant(), now).toMillis() / MILLIS_PER_SECOND;
                    return new AssessmentPopulationSnapshot(row.getLong("active"), row.getLong("online"),
                            row.getLong("silent"), pending, row.getLong("invalid_metadata"),
                            row.getLong("overdue"), age, now.getEpochSecond());
                }, Timestamp.from(silentBefore), Timestamp.from(overdueBefore), Timestamp.from(now));
    }
}
