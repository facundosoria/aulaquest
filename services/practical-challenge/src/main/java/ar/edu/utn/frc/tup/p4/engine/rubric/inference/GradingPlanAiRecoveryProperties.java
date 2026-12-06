package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Timeline of a plan AI inference that does not answer, measured from its first reservation.
 *
 * <p>An operation whose outcome is still uncertain after {@code resendAfter} is cancelled and sent again under a
 * new identity. After {@code provisionalAfter} the attempt stops waiting for it and a provisional grade is
 * published. The {@code backgroundDelays} are absolute offsets from the submission, not accumulated waits: the
 * last one is the final automatic retry, and past it the item waits for the teacher.
 *
 * @param resendAfter age of an uncertain attempt after which it is sent again under a new identity
 * @param provisionalAfter age of the first reservation after which a provisional grade is published
 * @param backgroundDelays absolute offsets from the submission of each background retry, ascending
 */
@ConfigurationProperties(prefix = "app.grading-plan.ai-recovery")
@SuppressWarnings("PMD.CommentSize")
public record GradingPlanAiRecoveryProperties(
        @DefaultValue("10m") Duration resendAfter,
        @DefaultValue("30m") Duration provisionalAfter,
        @DefaultValue({"1h", "3h", "6h", "24h"}) List<Duration> backgroundDelays) {

    /** Rejects timelines that could loop, go backwards or schedule an immediate send. */
    @SuppressWarnings("PMD.UnusedAssignment")
    public GradingPlanAiRecoveryProperties {
        requirePositive(resendAfter, "resendAfter");
        requirePositive(provisionalAfter, "provisionalAfter");
        if (backgroundDelays == null || backgroundDelays.isEmpty()) {
            throw new IllegalArgumentException("The AI recovery backgroundDelays must not be empty");
        }
        Duration previous = Duration.ZERO;
        for (Duration delay : backgroundDelays) {
            requirePositive(delay, "backgroundDelays");
            if (delay.compareTo(previous) <= 0) {
                throw new IllegalArgumentException("The AI recovery backgroundDelays must be strictly ascending");
            }
            previous = delay;
        }
        backgroundDelays = List.copyOf(backgroundDelays);
    }

    /**
     * Instant of the first background retry, counted from the delivery.
     *
     * @param deliveredAt instant the work was delivered
     * @return the delivery plus the first background delay
     */
    public java.time.Instant firstBackgroundAt(java.time.Instant deliveredAt) {
        return deliveredAt.plus(backgroundDelays.getFirst());
    }

    /**
     * Instant of the next background retry that still lies ahead.
     *
     * @param deliveredAt instant the work was delivered
     * @param now current instant
     * @return the first absolute retry instant after now, or empty when the last one has already come
     */
    public java.util.Optional<java.time.Instant> nextBackgroundAfter(java.time.Instant deliveredAt,
            java.time.Instant now) {
        return backgroundDelays.stream().map(deliveredAt::plus).filter(at -> at.isAfter(now)).findFirst();
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("The AI recovery " + name + " must be positive");
        }
    }
}
