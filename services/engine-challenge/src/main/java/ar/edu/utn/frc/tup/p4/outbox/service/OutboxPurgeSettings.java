package ar.edu.utn.frc.tup.p4.outbox.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Operational thresholds, batch limits, and cycle boundaries for outbox event purging.
 *
 * <p>Encapsulates all configurable settings for the outbox cleanup workflow:
 * <ul>
 *   <li>{@code app.outbox.retention-days}: retention period in days before pruning terminal events (default: 14).</li>
 *   <li>{@code app.outbox.purge-batch-size}: maximum events deleted per transaction chunk (default: 500).</li>
 *   <li>{@code app.outbox.purge-max-batches}: maximum transaction chunks executed per run cycle (default: 50).</li>
 * </ul>
 *
 * <p>Grouping these operational thresholds into a dedicated record ensures clean dependency injection,
 * allows centralized configuration management, and avoids exceeding Checkstyle constructor parameter limits
 * in {@link OutboxPurgeService}.
 *
 * @param retentionDays retention window in days before terminal events (PUBLISHED or CANCELLED) become eligible
 * @param batchSize maximum number of event rows processed and deleted in a single database transaction chunk
 * @param maxBatches maximum number of transaction chunks permitted in a single scheduled or manual purge execution
 * @see OutboxPurgeService
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public record OutboxPurgeSettings(
        @Value("${app.outbox.retention-days:14}") int retentionDays,
        @Value("${app.outbox.purge-batch-size:500}") int batchSize,
        @Value("${app.outbox.purge-max-batches:50}") int maxBatches
) {

    /** Default retention period in days applied when no custom property is provided. */
    public static final int DEFAULT_RETENTION_DAYS = 14;

    /** Default batch size for chunked database transactions. */
    public static final int DEFAULT_BATCH_SIZE = 500;

    /** Default maximum transaction chunks processed in a single cycle. */
    public static final int DEFAULT_MAX_BATCHES = 50;

    /** Shared default settings instance providing standard operational thresholds. */
    public static final OutboxPurgeSettings DEFAULT = new OutboxPurgeSettings(
            DEFAULT_RETENTION_DAYS, DEFAULT_BATCH_SIZE, DEFAULT_MAX_BATCHES);
}
