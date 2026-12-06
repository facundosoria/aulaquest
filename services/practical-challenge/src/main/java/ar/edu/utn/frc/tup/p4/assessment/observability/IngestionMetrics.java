package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentAppendResult;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionFailure;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.Counter;

/**
 * Optional, bounded, best-effort ingestion meters, never an evidence store.
 */
@Component
public class IngestionMetrics {
    /** Explicit service latency SLOs; no percentile histogram explosion across routes. */
    private static final Duration[] DURATION_SLOS = {
        Duration.parse("PT0.01S"), Duration.parse("PT0.025S"), Duration.parse("PT0.05S"),
        Duration.parse("PT0.1S"), Duration.parse("PT0.25S"), Duration.parse("PT0.5S"),
        Duration.parse("PT1S"), Duration.parse("PT2S"), Duration.parse("PT5S")
    };
    /** Positive absolute-skew buckets, in seconds. */
    private static final double[] SKEW_SLOS_SECONDS = {0.1, 0.5, 1, 2, 5, 10, 30, 60};
    /** Evidence stores signed milliseconds; metrics summarize absolute seconds. */
    private static final double MILLIS_PER_SECOND = 1000.0;
    /** Outcome for domain validation and rate-limit rejections. */
    private static final String REJECTED_OUTCOME = "rejected";
    /** Closed reason for unexpected service and liveness failures. */
    private static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    /** The closed client contract, plus a safe fallback for future catalog additions. */
    private static final Set<String> EVENT_TYPES = Set.of("CLIENT_LOGOUT", "APP_FOCUS_LOST", "APP_FOCUS_GAINED",
            "HEARTBEAT", "ENV_REPORTED", "FILE_CHANGED", "FILE_SNAPSHOT", "PTY_COMMAND", "PTY_OUTPUT",
            "RUN_STARTED", "RUN_FINISHED", "EGRESS_BLOCKED", "REDACTION_APPLIED", "BUFFER_RESUMED",
            "CAPTURE_INTERRUPTED", "CAPTURE_RESUMED", "EDITOR_COPY", "EDITOR_PASTE", "EDITOR_INSERTION", "PREVIEW_WINDOW_OPENED",
            "PREVIEW_WINDOW_CLOSED", "DEVTOOLS_OPENED", "DEVTOOLS_CLOSED", "BROWSER_CONSOLE_SUMMARY", "BROWSER_CONSOLE_LOG",
            "DEVTOOLS_CONSOLE_COMMAND", "APP_QUIT", "IDE_AI_SETTINGS_CHANGED", "AGENT_EDIT_REVERTED",
            "AGENT_EDIT_PROPOSED", "AGENT_EDIT_RESOLVED", "OTHER");
    /** Optional registry, following SessionMetrics' encapsulation. */
    private final ObjectProvider<MeterRegistry> registry;

    /** Creates the optional bounded meter catalog.
     * @param meters optional registry
     */
    public IngestionMetrics(ObjectProvider<MeterRegistry> meters) {
        this.registry = meters;
        safely(meter -> {
            counter(meter, "accepted", "NONE");
            counter(meter, "duplicate", "NONE");
            for (AssessmentIngestionFailure reason : AssessmentIngestionFailure.values()) {
                counter(meter, REJECTED_OUTCOME, reason.name());
            }
            counter(meter, REJECTED_OUTCOME, "RATE_LIMITED");
            for (String reason : Set.of(INTERNAL_ERROR, "ROLLBACK", "TRANSACTION_UNKNOWN")) {
                counter(meter, "error", reason);
            }
            for (String type : EVENT_TYPES) {
                meter.counter("assessment.ingestion.events.stored", "event_type", type);
            }
            for (AssessmentAppendResult.Placement placement : AssessmentAppendResult.Placement.values()) {
                meter.counter("assessment.ingestion.chain", "verdict", placement.name());
            }
            meter.counter("assessment.ingestion.signal.failures", "reason", INTERNAL_ERROR);
            timer(meter);
            size(meter);
            skew(meter);
        });
    }

    /**
     * Counts an append result only after its enclosing transaction completes.
     * @param result actual persistence disposition
     * @param batch verified evidence, retained only until transaction completion
     */
    public void appended(AssessmentAppendResult result, AssessmentBatch batch) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_COMMITTED) {
                        committed(result, batch);
                    } else {
                        failed(status == STATUS_ROLLED_BACK ? "ROLLBACK" : "TRANSACTION_UNKNOWN");
                    }
                }
            });
        } else if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            committed(result, batch);
        } else {
            // A transaction without completion notifications cannot establish durability here.
            failed("TRANSACTION_UNKNOWN");
        }
    }

    private void committed(AssessmentAppendResult result, AssessmentBatch batch) {
        safely(meters -> {
            counter(meters, result.inserted() ? "accepted" : "duplicate", "NONE").increment();
            if (result.inserted()) {
                batch.events().forEach(event -> meters.counter("assessment.ingestion.events.stored", "event_type",
                        EVENT_TYPES.contains(event.type()) ? event.type() : "OTHER").increment());
                meters.counter("assessment.ingestion.chain", "verdict", result.placement().name()).increment();
                size(meters).record(batch.events().size());
                skew(meters).record(Math.abs((double) result.receipt().skewMs()) / MILLIS_PER_SECOND);
            }
        });
    }

    /** Counts a rejected invocation without an append result.
     * @param reason closed domain rejection category
     */
    public void rejected(AssessmentIngestionFailure reason) {
        safely(meters -> counter(meters, REJECTED_OUTCOME, reason.name()).increment());
    }

    /** A rate-limited invocation reached the service, but never verified or appended. */
    public void rateLimited() {
        safely(meters -> counter(meters, REJECTED_OUTCOME, "RATE_LIMITED").increment());
    }

    /** An invocation without an append result failed internally. */
    public void failed() {
        failed(INTERNAL_ERROR);
    }

    private void failed(String reason) {
        safely(meters -> counter(meters, "error", reason).increment());
    }

    /**
     * Separate from durable append outcomes, even if the response becomes 5xx.
     */
    public void signalFailed() {
        safely(meters -> meters.counter("assessment.ingestion.signal.failures", "reason", INTERNAL_ERROR)
                .increment());
    }

    /** Records service duration regardless of outcome.
     * @param elapsedNanos service duration including verification, append and liveness
     */
    public void duration(long elapsedNanos) {
        safely(meters -> timer(meters).record(elapsedNanos, TimeUnit.NANOSECONDS));
    }

    private Counter counter(MeterRegistry meters, String outcome, String reason) {
        return meters.counter("assessment.ingestion.batches", "outcome", outcome, "reason", reason);
    }

    private Timer timer(MeterRegistry meters) {
        return Timer.builder("assessment.ingestion.duration").serviceLevelObjectives(DURATION_SLOS).register(meters);
    }

    private DistributionSummary size(MeterRegistry meters) {
        return DistributionSummary.builder("assessment.ingestion.batch.size").baseUnit("events").register(meters);
    }

    private DistributionSummary skew(MeterRegistry meters) {
        return DistributionSummary.builder("assessment.ingestion.clock.skew.absolute").baseUnit("seconds")
                .serviceLevelObjectives(SKEW_SLOS_SECONDS).register(meters);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void safely(Consumer<MeterRegistry> action) {
        try {
            registry.ifAvailable(action);
        } catch (RuntimeException ignored) {
            // Observability must never change ingestion or transaction outcomes.
        }
    }
}
