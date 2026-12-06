package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Delays of the durable recovery schedule.
 *
 * <p>Defaults keep both delays well inside the external window of a plan inference: an uncertain
 * operation is reconciled every fifteen minutes and a confirmed non-dispatch is retried after two
 * minutes, so a student never waits hours for a model that was merely unavailable. The one-time
 * teacher notice is due after twenty-four hours without a correction.
 *
 * <p>The only exception is an operation the peer reported as accepted or still running. Looking
 * it up is read-only and never starts or regenerates an inference, so it is polled shortly after
 * the reservation, with a growing but capped wait, inside a bounded window. Once the window is over
 * it falls back to the slow reconcile cadence. A dispatch is never repeated because of it.
 *
 * @param reconcileDelay delay before reconciling an uncertain operation
 * @param retryDelay delay before retrying a confirmed non-dispatch
 * @param noticeDelay delay before the single teacher notice
 * @param pollDelay first and shortest wait between lookups of an accepted operation
 * @param pollMaxDelay longest wait between lookups of an accepted operation
 * @param pollWindow time after the reservation during which an accepted operation is polled
 */
@ConfigurationProperties(prefix = "app.engine.grading.recovery")
@SuppressWarnings("PMD.CommentSize")
public record GradingRecoveryProperties(
        @DefaultValue("15m") Duration reconcileDelay,
        @DefaultValue("2m") Duration retryDelay,
        @DefaultValue("24h") Duration noticeDelay,
        @DefaultValue("15s") Duration pollDelay,
        @DefaultValue("60s") Duration pollMaxDelay,
        @DefaultValue("10m") Duration pollWindow) {

    /** Rejects non-positive delays instead of scheduling immediate loops. */
    public GradingRecoveryProperties {
        requirePositive(reconcileDelay, "reconcileDelay");
        requirePositive(retryDelay, "retryDelay");
        requirePositive(noticeDelay, "noticeDelay");
        requirePositive(pollDelay, "pollDelay");
        requirePositive(pollMaxDelay, "pollMaxDelay");
        requirePositive(pollWindow, "pollWindow");
        if (pollMaxDelay.compareTo(pollDelay) < 0) {
            throw new IllegalArgumentException("The recovery pollMaxDelay must not be shorter than pollDelay");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("The recovery " + name + " must be positive");
        }
    }
}
