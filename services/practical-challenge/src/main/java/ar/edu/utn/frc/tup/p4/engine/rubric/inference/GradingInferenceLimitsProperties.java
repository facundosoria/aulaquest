package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Execution bounds that every grading inference asks the peer for.
 *
 * <p>The peer clamps the output bound to its own evaluation cap and rejects a deadline above its
 * practical-inference policy, so a deployment must keep {@code timeoutMs} within the peer's
 * {@code max-timeout}. The deadline must also stay far below the recovery poll window, so a call that
 * times out at the provider is looked up while it is still being polled.
 *
 * @param timeoutMs requested deadline of the model call, in milliseconds
 * @param maxOutputTokens requested bound of the model output, in tokens
 */
@ConfigurationProperties(prefix = "app.engine.grading.inference")
@SuppressWarnings("PMD.CommentSize")
public record GradingInferenceLimitsProperties(
        @DefaultValue("240000") int timeoutMs,
        @DefaultValue("8192") int maxOutputTokens) {

    /** Rejects bounds the wire request would refuse at runtime. */
    public GradingInferenceLimitsProperties {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("app.engine.grading.inference.timeout-ms must be positive");
        }
        if (maxOutputTokens <= 0) {
            throw new IllegalArgumentException("app.engine.grading.inference.max-output-tokens must be positive");
        }
    }
}
