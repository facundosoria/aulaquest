package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.ReviewCalibrationPolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.ReviewDecisionPort;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Calibrates the semantic reviewer from the published corrections of each rubric version.
 *
 * <p>The count is read from durable academic feedback, not from a counter that could drift.
 * A missing rubric version falls back to reviewing, which is the safe side.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class LlmGradingReviewDecision implements ReviewDecisionPort {

    /** Corrections always reviewed before sampling starts. */
    private static final long CALIBRATION_SIZE = 20L;
    /** One reviewed correction out of this many after calibration. */
    private static final long SAMPLING_EVERY = 10L;

    /** Durable published corrections. */
    private final LlmGradingFeedbackJpaRepository feedback;
    /** Pure sampling rule. */
    private final ReviewCalibrationPolicy policy = new ReviewCalibrationPolicy(CALIBRATION_SIZE, SAMPLING_EVERY);

    /**
     * Creates the decision from durable feedback counts.
     * @param feedback published corrections
     */
    public LlmGradingReviewDecision(LlmGradingFeedbackJpaRepository feedback) {
        this.feedback = feedback;
    }

    @Override
    public boolean requiresReview(UUID rubricVersionId, UUID inferenceId) {
        if (rubricVersionId == null || inferenceId == null) {
            return true;
        }
        return policy.requiresReview(inferenceId, feedback.countPublishedForRubric(rubricVersionId));
    }
}
