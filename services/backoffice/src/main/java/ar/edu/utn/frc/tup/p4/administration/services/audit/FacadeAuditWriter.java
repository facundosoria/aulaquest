package ar.edu.utn.frc.tup.p4.administration.services.audit;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

/** Records successful remote mutations in an independent local transaction. */
@Component
@RequiredArgsConstructor
@Slf4j
public class FacadeAuditWriter {

    /** Event-tagged counter for audit persistence failures after remote success. */
    private static final String FAILURE_COUNTER = "backoffice_audit_write_failures_total";

    /** Append-only recorder sharing the short local transaction. */
    private final AuditRecorder recorder;

    /** Suspends any caller transaction while the audit write completes. */
    private final PlatformTransactionManager transactionManager;

    /** Low-cardinality operational signal for failed audit writes. */
    private final MeterRegistry meterRegistry;

    /** Call only after remote success; contract errors still propagate.
     * The template catches storage and transaction failures at any step.
     * @param record action with no remote secrets in its snapshots
     */
    public void write(AuditRecord record) {
        Objects.requireNonNull(record, "The audit record must not be null");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            transaction.executeWithoutResult(status -> recorder.record(record));
        } catch (RuntimeException exception) {
            // Never log the exception: database diagnostics can contain payloads.
            log.error("Audit write failed: event_type={} entity_key={}", record.getEventType(), record.getEntityKey());
            meterRegistry.counter(FAILURE_COUNTER, "event_type", record.getEventType()).increment();
        }
    }
}
