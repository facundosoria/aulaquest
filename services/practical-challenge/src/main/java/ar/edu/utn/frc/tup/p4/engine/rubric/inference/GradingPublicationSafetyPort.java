package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.util.Set;

/** Required independent evidence, confidentiality and no-solution review; structural parsing is not approval. */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public interface GradingPublicationSafetyPort {

    /**
     * Reviews the correlated grade explanations and each optional code observation.
     * Implementations must verify core evidence and all student-visible text against protected input.
     * @param request original retained private input
     * @param output correlated, structurally checked output
     * @return approval of core feedback plus indexes of independently approved optional comments
     */
    Assessment assess(GradingInferenceRequest request, GradingInferencePort.Completed output);

    /**
     * Reviews the output of one numbered attempt of the inference; see {@link #assess(GradingInferenceRequest,
     * GradingInferencePort.Completed)}.
     * @param request original retained private input
     * @param output correlated, structurally checked output
     * @param attemptNo number of the attempt that produced the output, starting at 1
     * @return approval of core feedback plus indexes of independently approved optional comments
     */
    default Assessment assess(GradingInferenceRequest request, GradingInferencePort.Completed output,
            int attemptNo) {
        return assess(request, output);
    }

    /**
     * Positive approval is required; absent/unavailable review must never be interpreted as approval.
     * @param coreApproved whether scores, criterion explanations and general summary are safe and grounded
     * @param approvedComments zero-based indexes of safe optional comments; never replacement text
     * @param violation named violation when the core feedback was refused ({@code UNSAFE_TEXT} for a deterministic
     *        refusal), or null
     */
    record Assessment(boolean coreApproved, Set<Integer> approvedComments, String violation) {
        /** Defensively copies the approval evidence. */
        public Assessment {
            approvedComments = approvedComments == null ? Set.of() : Set.copyOf(approvedComments);
        }

        /**
         * Assessment that names no violation.
         * @param coreOk whether scores, criterion explanations and general summary are safe and grounded
         * @param commentIndexes zero-based indexes of safe optional comments
         */
        public Assessment(boolean coreOk, Set<Integer> commentIndexes) {
            this(coreOk, commentIndexes, null);
        }
    }
}
