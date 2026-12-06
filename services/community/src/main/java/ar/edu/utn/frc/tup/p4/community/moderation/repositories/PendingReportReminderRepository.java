package ar.edu.utn.frc.tup.p4.community.moderation.repositories;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.PendingReportReminder;
import java.time.Instant;
import java.time.Duration;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Claims durable reminder deliveries without duplicating them across replicas. */
@Repository
public class PendingReportReminderRepository {

    /** Minimum age of pending work and minimum interval between deliveries. */
    private static final Duration INTERVAL = Duration.ofDays(2);

    /** Claims are ordered consistently to avoid conflicting replica lock orders. */
    private static final String CLAIM_DUE = """
            WITH pending AS (
                SELECT cohort_id, count(*) AS pending_count, min(created_at) AS oldest_pending
                FROM content_reports WHERE status = 'PENDING' GROUP BY cohort_id
            ), recipients AS (
                SELECT DISTINCT c.organization_id, m.cohort_id, m.student_user_id AS recipient_user_id
                FROM cohort_moderator_assignments m
                JOIN cohort_communities c ON c.cohort_id = m.cohort_id AND c.status = 'ACTIVE'
                JOIN pending p ON p.cohort_id = m.cohort_id
                WHERE m.revoked_at IS NULL AND (m.expires_at IS NULL OR m.expires_at > ?)
                  AND p.oldest_pending <= ?
                ORDER BY c.organization_id, m.cohort_id, m.student_user_id
            ), claimed AS (
                INSERT INTO report_reminder_deliveries
                    (organization_id, cohort_id, recipient_user_id, last_notified_at)
                SELECT organization_id, cohort_id, recipient_user_id, ? FROM recipients
                ON CONFLICT (organization_id, cohort_id, recipient_user_id)
                DO UPDATE SET last_notified_at = EXCLUDED.last_notified_at
                WHERE report_reminder_deliveries.last_notified_at <= ?
                RETURNING cohort_id, recipient_user_id
            )
            SELECT claimed.cohort_id, claimed.recipient_user_id, p.pending_count
            FROM claimed JOIN pending p USING (cohort_id)
            """;

    /** Database used by the delivery cursor and the business transaction. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the delivery repository.
     *
     * @param pJdbc transactional database client
     */
    public PendingReportReminderRepository(final JdbcTemplate pJdbc) {
        this.jdbc = pJdbc;
    }

    /**
     * Claims due recipient/cohort pairs in the caller's transaction.
     *
     * @param now current time
     * @return summaries claimed by this invocation
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<PendingReportReminder> claimDue(final Instant now) {
        final Timestamp current = Timestamp.from(now);
        final Timestamp cutoff = Timestamp.from(now.minus(INTERVAL));
        return jdbc.query(CLAIM_DUE, (row, index) -> new PendingReportReminder(
                row.getObject("cohort_id", UUID.class), row.getObject("recipient_user_id", UUID.class),
                row.getLong("pending_count")), current, cutoff, current, cutoff);
    }
}
