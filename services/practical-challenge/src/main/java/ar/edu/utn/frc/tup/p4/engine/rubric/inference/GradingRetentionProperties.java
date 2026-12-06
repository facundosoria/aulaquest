package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Small daily database-only cleanup, configured through explicit environment mappings.
 *
 * @param days retention period after definitive correction
 * @param batchSize maximum payloads erased per run
 */
@ConfigurationProperties(prefix = "app.engine.grading.retention")
@SuppressWarnings("PMD.CommentSize")
public record GradingRetentionProperties(int days, int batchSize) {

    /** Upper bound accepted for the retention period. */
    private static final int MAX_DAYS = 3650;
    /** Upper bound accepted for one cleanup batch. */
    private static final int MAX_BATCH = 1000;

    /** Rejects unsafe limits during property binding rather than silently disabling cleanup. */
    public GradingRetentionProperties {
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("app.engine.grading.retention.days must be between 1 and 3650");
        }
        if (batchSize < 1 || batchSize > MAX_BATCH) {
            throw new IllegalArgumentException("app.engine.grading.retention.batch-size must be between 1 and 1000");
        }
    }
}
