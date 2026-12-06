package ar.edu.utn.frc.tup.p4.services;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Parameters of the course import creation queue ({@code app.course-import.jobs}).
 *
 * @param enabled whether the worker processes queued imports
 * @param pollMs how often it looks for ready imports
 * @param initialDelayMs scheduler initial delay
 * @param batchSize imports claimed per pass
 * @param maxAttempts attempts before marking the import FAILED
 * @param lease worker lease
 * @param workers executor threads
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.course-import.jobs")
public record CourseImportJobProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("2000") @Min(1) long pollMs,
        @DefaultValue("5000") @Min(0) long initialDelayMs,
        @DefaultValue("3") @Min(1) int batchSize,
        @DefaultValue("3") @Min(1) int maxAttempts,
        @NotNull @DefaultValue("60s") Duration lease,
        @DefaultValue("1") @Min(1) int workers) {

    /**
     * Rejects an invalid lease at startup.
     *
     * @throws IllegalArgumentException if the lease is not positive
     */
    public CourseImportJobProperties {
        if (lease != null && (lease.isZero() || lease.isNegative())) {
            throw new IllegalArgumentException("app.course-import.jobs.lease debe ser positiva");
        }
    }
}
