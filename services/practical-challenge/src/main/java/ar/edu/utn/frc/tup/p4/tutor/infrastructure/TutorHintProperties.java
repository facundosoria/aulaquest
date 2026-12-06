package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Progressive unlock of the tutor hint ladder (1 idea, 2 strategy, 3 pseudocode, 4 skeleton with gaps).
 *
 * @param unlockAfter time on a step after which the next one unlocks
 * @param failedRunsPerStep failed runs on a step that unlock the next one
 * @param maxStep highest step, 1 to 4
 */
@ConfigurationProperties(prefix = "app.tutor.hint")
@SuppressWarnings({"PMD.AvoidLiteralsInIfCondition", "PMD.CommentSize"})
public record TutorHintProperties(@DefaultValue("10m") Duration unlockAfter,
        @DefaultValue("3") int failedRunsPerStep, @DefaultValue("4") int maxStep) {

    /** Highest step the contract defines. */
    public static final int LAST_STEP = 4;

    /** Validates the values at startup. */
    public TutorHintProperties {
        if (unlockAfter == null || unlockAfter.isZero() || unlockAfter.isNegative()) {
            throw new IllegalArgumentException("app.tutor.hint.unlock-after must be positive");
        }
        if (failedRunsPerStep < 1) {
            throw new IllegalArgumentException("app.tutor.hint.failed-runs-per-step must be at least 1");
        }
        if (maxStep < 1 || maxStep > LAST_STEP) {
            throw new IllegalArgumentException("app.tutor.hint.max-step must be between 1 and 4");
        }
    }
}
