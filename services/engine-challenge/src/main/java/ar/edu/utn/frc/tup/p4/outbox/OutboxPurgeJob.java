package ar.edu.utn.frc.tup.p4.outbox;

import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled background job that periodically purges terminal outbox events.
 *
 * <p>Operational characteristics:
 * <ul>
 *   <li><b>Conditional Registration:</b> Only active when {@code app.outbox.purge-enabled=true} is explicitly configured
 *       in application properties, preventing unintended execution in integration test environments.</li>
 *   <li><b>Configurable Schedule:</b> Scheduled via cron expression {@code ${app.outbox.purge-cron:0 0 3 * * *}}
 *       (defaulting to daily execution at 03:00 AM server time).</li>
 *   <li><b>Multi-Replica Safe:</b> Coordinates safely across concurrent service replicas by delegating to
 *       {@link OutboxPurgeService}, which uses PostgreSQL session-level advisory locks for mutual exclusion.</li>
 *   <li><b>Chunked Transactions:</b> Prunes published and cancelled events older than the configured retention threshold
 *       in small, bounded transaction chunks to prevent database WAL saturation and long table locks.</li>
 * </ul>
 *
 * @see OutboxPurgeService
 * @see OutboxPurgeResponse
 */
@Component
@ConditionalOnProperty(name = "app.outbox.purge-enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class OutboxPurgeJob {

    /** Underlying outbox purge orchestrator. */
    private final OutboxPurgeService purgeService;

    /**
     * Constructs the scheduled purge job with the required purge service orchestrator.
     *
     * @param service outbox purge service orchestrator
     */
    public OutboxPurgeJob(OutboxPurgeService service) {
        purgeService = service;
    }

    /**
     * Executes the scheduled outbox purge workflow.
     *
     * <p>Purges terminal events (PUBLISHED or CANCELLED) older than the configured retention window
     * (default 14 days), excluding any events linked to Accounting confirmations or rejections.
     *
     * @return total count of deleted outbox records across all processed batches
     */
    @Scheduled(cron = "${app.outbox.purge-cron:0 0 3 * * *}")
    public int purge() {
        // Delegate purge execution using configured default retention days and max batch limit
        OutboxPurgeResponse response = purgeService.purge(null, null);

        // Return total deleted count
        return response.deletedCount();
    }
}
