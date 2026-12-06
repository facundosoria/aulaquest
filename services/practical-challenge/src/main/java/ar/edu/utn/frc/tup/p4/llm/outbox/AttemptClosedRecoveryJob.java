package ar.edu.utn.frc.tup.p4.llm.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Bounded startup and periodic recovery with a rotating, in-memory scan cursor. */
@Component
@Slf4j
@RequiredArgsConstructor
@EnableConfigurationProperties(AttemptClosedRecoveryProperties.class)
@ConditionalOnProperty(prefix = "app.llm.outbox-recovery", name = "enabled", havingValue = "true")
public class AttemptClosedRecoveryJob {
    /** Missing candidates, not broker delivery retries. */
    private final MissingAttemptClosedRepository missing;
    /** Per-attempt transaction boundary. */
    private final AttemptClosedRecoveryService recovery;
    /** Scheduling and work bounds. */
    private final AttemptClosedRecoveryProperties properties;
    /** Retained across scans so permanently bad early rows cannot starve later rows. */
    private String afterId = "";

    /** Scans at most the configured budget; failures are retried after cursor wrap. */
    @Scheduled(initialDelayString = "${app.llm.outbox-recovery.initial-delay:PT10S}",
            fixedDelayString = "${app.llm.outbox-recovery.interval:PT1M}")
    public synchronized void recoverMissing() {
        try {
            recoverBatches();
        } catch (RuntimeException failure) {
            log.warn("LLM outbox recovery scan failed ({})", failure.getClass().getSimpleName());
        }
    }

    private void recoverBatches() {
        for (int batch = 0; batch < properties.maxBatchesPerRun(); batch++) {
            var candidates = missing.findMissing(afterId, PageRequest.of(0, properties.batchSize()));
            if (candidates.isEmpty()) {
                afterId = "";
                return;
            }
            for (String attemptId : candidates) {
                try {
                    recovery.recover(attemptId);
                } catch (RuntimeException failure) {
                    log.warn("LLM outbox recovery failed for attempt {} ({})",
                            attemptId, failure.getClass().getSimpleName());
                }
                afterId = attemptId;
            }
        }
    }
}
