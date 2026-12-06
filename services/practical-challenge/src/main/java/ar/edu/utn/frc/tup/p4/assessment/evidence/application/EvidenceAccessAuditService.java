package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceAccessAuditRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * Records every evidence read with actor and time while the audit is enabled (TML-023).
 * It is enabled by default ({@code app.assessment.evidence.audit-enabled}); with it
 * disabled a read writes no row and still works, so the recommended audit never becomes
 * a hidden mandatory requirement (US 262, CA3). When enabled, the audit is written before
 * the response is returned, in the same path: if it cannot be written, the read fails,
 * because an audit that can be lost is not an audit.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class EvidenceAccessAuditService {

    /** Append-only audit store. */
    private final EvidenceAccessAuditRepository repository;

    /** Clock of the module, so tests can fix the instant. */
    private final Clock clock;

    /** Read switches of the evidence model. */
    private final EvidenceProperties properties;

    /**
     * Creates the audit service.
     * @param auditRepository append-only audit store
     * @param assessmentClock the module clock
     * @param evidenceProperties read switches, the audit enabled flag included
     */
    public EvidenceAccessAuditService(EvidenceAccessAuditRepository auditRepository, Clock assessmentClock,
            EvidenceProperties evidenceProperties) {
        this.repository = auditRepository;
        this.clock = assessmentClock;
        this.properties = evidenceProperties;
    }

    /**
     * Records a granted read.
     * @param read the read to record
     */
    public void granted(Read read) {
        append(read, "GRANTED");
    }

    /**
     * Records a refused read. A repeated denial is information, so it is recorded too.
     * @param read the read to record
     */
    public void denied(Read read) {
        append(read, "DENIED");
    }

    private void append(Read read, String outcome) {
        if (!properties.auditEnabled()) {
            return;
        }
        repository.append(new EvidenceAccessAuditRepository.AuditRecord(read.attemptId(), read.actorId(),
                read.actorRoles(), read.action(), outcome, sanitize(read.cursorUsed()), read.itemCount(),
                Instant.now(clock), read.sourceIp()));
    }

    private String sanitize(String cursor) {
        // A cursor is client-supplied and manipulable: never store it raw.
        if (cursor == null) {
            return null;
        }
        return Integer.toHexString(cursor.hashCode());
    }

    /**
     * One evidence read to record.
     *
     * @param attemptId the attempt read
     * @param actorId the caller
     * @param actorRoles the caller roles
     * @param action SUMMARY, TIMELINE or PAYLOAD
     * @param cursorUsed the sanitized cursor, or null
     * @param itemCount the number of items returned, or null
     * @param sourceIp the resolved source IP, or null
     */
    public record Read(String attemptId, String actorId, String actorRoles, String action, String cursorUsed,
            Integer itemCount, String sourceIp) {
    }
}
