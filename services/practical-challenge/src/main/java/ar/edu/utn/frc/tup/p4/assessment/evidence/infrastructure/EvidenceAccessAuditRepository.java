package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only persistence of the evidence access audit (TML-023). The table is
 * protected by a BEFORE UPDATE OR DELETE trigger, so only inserts happen here.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class EvidenceAccessAuditRepository {

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the audit repository.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public EvidenceAccessAuditRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbcTemplate = evidenceJdbcTemplate;
    }

    /**
     * Appends one audit row.
     * @param record the read to record
     */
    public void append(AuditRecord record) {
        jdbcTemplate.update("""
                INSERT INTO evidence_access_audit (audit_id, attempt_id, actor_id, actor_roles, action,
                    outcome, cursor_used, item_count, occurred_at, source_ip)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), record.attemptId(), record.actorId(), record.actorRoles(),
                record.action(), record.outcome(), record.cursorUsed(), record.itemCount(),
                java.sql.Timestamp.from(record.occurredAt()), record.sourceIp());
    }

    /**
     * One evidence read.
     *
     * @param attemptId the attempt read
     * @param actorId the caller
     * @param actorRoles the caller roles
     * @param action SUMMARY, TIMELINE, PAYLOAD or TUTOR_INTERACTIONS
     * @param outcome GRANTED or DENIED
     * @param cursorUsed the sanitized cursor, or null
     * @param itemCount the number of items returned, or null
     * @param occurredAt the read instant
     * @param sourceIp the resolved source IP, or null
     */
    public record AuditRecord(String attemptId, String actorId, String actorRoles, String action,
            String outcome, String cursorUsed, Integer itemCount, Instant occurredAt, String sourceIp) {
    }
}
