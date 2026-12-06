package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.stream.IntStream;

/**
 * Resource budgets, independently configurable without changing evidence or flag thresholds.
 * @param maxSeries numeric series budget
 * @param maxLanes session lane budget
 * @param maxSpans state interval budget
 * @param maxMarkers marker and episode budget
 * @param maxResponseBytes serialized JSON byte budget
 * @param maxHistoryBatches full batch history budget
 * @param maxHistoryTransitions full transition history budget
 * @param perActorConcurrency simultaneous reads per validated actor
 * @param globalConcurrency simultaneous reads per instance
 * @param queryTimeoutSeconds database statement cancellation timeout
 * @param endpointTimeoutSeconds local read budget, excluding remote authorization and audit
 * @param clockJoinWindow maximum distance between joined anomalous batch samples
 */
@ConfigurationProperties("app.assessment.evidence.telemetry")
@SuppressWarnings("PMD.CommentSize")
public record TelemetryProperties(
        @DefaultValue("64") int maxSeries, @DefaultValue("50") int maxLanes,
        @DefaultValue("2000") int maxSpans, @DefaultValue("1000") int maxMarkers,
        @DefaultValue("1048576") int maxResponseBytes, @DefaultValue("20000") int maxHistoryBatches,
        @DefaultValue("6000") int maxHistoryTransitions, @DefaultValue("2") int perActorConcurrency,
        @DefaultValue("8") int globalConcurrency, @DefaultValue("2") int queryTimeoutSeconds,
        @DefaultValue("5") int endpointTimeoutSeconds, @DefaultValue("PT2M") Duration clockJoinWindow) {
    /** Validates budgets at startup. */
    public TelemetryProperties {
        if (IntStream.of(maxSeries, maxLanes, maxSpans, maxMarkers, maxResponseBytes, maxHistoryBatches,
                maxHistoryTransitions, perActorConcurrency, globalConcurrency, queryTimeoutSeconds,
                endpointTimeoutSeconds).anyMatch(value -> value < 1 || value == Integer.MAX_VALUE)
                || perActorConcurrency > globalConcurrency || clockJoinWindow == null
                || clockJoinWindow.isNegative() || clockJoinWindow.isZero() || clockJoinWindow.getNano() != 0) {
            throw new IllegalArgumentException("Telemetry budgets must be positive and actor concurrency <= global");
        }
    }
}
