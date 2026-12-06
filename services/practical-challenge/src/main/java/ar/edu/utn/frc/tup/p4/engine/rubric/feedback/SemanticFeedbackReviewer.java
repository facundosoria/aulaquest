package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;

import java.util.Set;

/**
 * Independent semantic review of grading feedback before publication.
 *
 * <p>It owns the judgement a deterministic guard cannot make: whether every criterion
 * explanation and the general summary are grounded in the supplied evidence, whether
 * they reveal private guidance under paraphrase, and whether they teach a solution.
 * Implementations must fail closed when they cannot establish an answer, and must never
 * approve text merely because parsing succeeded.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public interface SemanticFeedbackReviewer {

    /**
     * Reviews the correlated output that already passed structural validation.
     * @param request original retained input used for grounding
     * @param output structurally valid correlated output
     * @return approval of the core text and of individual optional comments
     */
    Review review(GradingInferenceRequest request, GradingInferencePort.Completed output);

    /**
     * Reviews the output of one numbered attempt. Each attempt of an inference is a different candidate, so each
     * one gets its own review identity at the peer; an implementation without that notion ignores the number.
     * @param request original retained input used for grounding
     * @param output structurally valid correlated output
     * @param attemptNo number of the attempt that produced the output, starting at 1
     * @return approval of the core text and of individual optional comments
     */
    default Review review(GradingInferenceRequest request, GradingInferencePort.Completed output, int attemptNo) {
        return review(request, output);
    }

    /**
     * Explicit verdict, never an implicit allow.
     * @param coreApproved whether every criterion explanation and the summary may be shown
     * @param approvedComments zero-based indexes of comments that may be shown
     * @param violation violation the reviewer named when it rejected the core text, or null
     */
    record Review(boolean coreApproved, Set<Integer> approvedComments, String violation) {
        /** Defensively copies the approval set. */
        public Review {
            approvedComments = approvedComments == null ? Set.of() : Set.copyOf(approvedComments);
        }

        /**
         * Verdict that names no violation.
         * @param coreOk whether every criterion explanation and the summary may be shown
         * @param commentIndexes zero-based indexes of comments that may be shown
         */
        public Review(boolean coreOk, Set<Integer> commentIndexes) {
            this(coreOk, commentIndexes, null);
        }
    }
}
