package ar.edu.utn.frc.tup.p4.llm.evaluation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the read of the AI-use evaluation.
 * @param pendingTimeout how long a deferred evaluation may stay pending before the read says it timed out;
 *        the stored result is not touched, so a late result of the evaluator still replaces the answer
 * @param underReviewTimeout minimum held duration and grace period after the review deadline before the read says
 *        the evaluation timed out; this setting does not extend Motor's correction deadline
 */
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.llm.evaluation")
public record AiEvaluationProperties(
        @DefaultValue("PT24H") Duration pendingTimeout,
        @DefaultValue("PT24H") Duration underReviewTimeout) {

    /** Validates both timeouts at startup. */
    public AiEvaluationProperties {
        if (pendingTimeout == null || pendingTimeout.isZero() || pendingTimeout.isNegative()) {
            throw new IllegalArgumentException("The AI evaluation pending timeout must be a positive duration");
        }
        if (underReviewTimeout == null || underReviewTimeout.isZero() || underReviewTimeout.isNegative()) {
            throw new IllegalArgumentException("The AI evaluation under-review timeout must be a positive duration");
        }
    }
}
